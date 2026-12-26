package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.HealthRecordExportError
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.SavedReportProfile
import dev.healthlog.android.models.ServerCapabilities
import dev.healthlog.android.repositories.ReportSelectionError
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** What goes into a report. The names come from the server, the choice is kept with the account. */
class ReportSelectionStore(
    private val capabilities: ServerCapabilitiesRepository,
    private val profiles: ReportSelectionRepository,
    /** A name whose module is off is not offered. */
    private val leafShown: (String) -> Boolean = { true },
) : LogoutClearable {
    sealed interface Unavailability {
        data class LoadFailed(val message: String) : Unavailability

        /** The server names none in this grammar. Only a newer app or server helps. */
        data object NoVocabulary : Unavailability
    }

    sealed interface Phase {
        data object Idle : Phase
        data object Loading : Phase
        data object Ready : Phase
        data class Unavailable(val why: Unavailability) : Phase
    }

    sealed interface Notice {
        /** The server refused a name, and the choice was made smaller. */
        data object RebuiltFromCapabilities : Notice
        data class DroppedRetiredLeaves(val count: Int) : Notice
    }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set

    /** In the order of the server. */
    var vocabulary: List<String> by mutableStateOf(emptyList())
        private set
    var groups: List<String> by mutableStateOf(emptyList())
        private set

    /** What is in here is in the report. */
    var chosen: Set<String> by mutableStateOf(emptySet())
        private set
    var hasSavedProfile by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)
        private set

    /** The parts behind [notice]: what is no longer in the choice. */
    var droppedLeaves: List<String> by mutableStateOf(emptyList())
        private set

    /** The server's names of the parts, see `ReportLeafDisplay`. */
    var labels: Map<String, String> by mutableStateOf(emptyMap())
        private set
    private var labelsLanguage: AppLanguage? = null
    var saveError: String? by mutableStateOf(null)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var format: ReportFormat by mutableStateOf(ReportFormat.pdf)
    var rangeDays by mutableStateOf(90)
    var includeCharts by mutableStateOf(true)

    val currentSelection: ReportSelection
        get() = ReportSelection(leaves = vocabulary.filter { it in chosen })

    /** Null while there is nothing true to send. */
    val resolvedSelection: ReportSelection?
        get() = currentSelection.takeIf { isReady }

    val isReady: Boolean
        get() = phase == Phase.Ready

    suspend fun loadIfNeeded() {
        if (phase == Phase.Idle) reload() else if (isReady && labelsLanguage != AppLanguage.current) renewNames()
    }

    /** The names come in the language of the request, and Android changes it while the app runs. What was chosen meanwhile stays. */
    private suspend fun renewNames() {
        val share = tryOrNull { capabilities.fetch() }?.share ?: return
        if (isReady) adoptNames(share)
    }

    private fun adoptNames(share: ServerCapabilities.Share) {
        labels = share.labels
        labelsLanguage = AppLanguage.current
    }

    suspend fun reload() {
        phase = Phase.Loading
        try {
            read()
        } catch (cancellation: CancellationException) {
            // The page went before the answer: the way back asks again, instead of waiting for ever.
            phase = Phase.Idle
            throw cancellation
        }
    }

    private suspend fun read() {
        val share = try {
            capabilities.fetch().share
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            phase = Phase.Unavailable(Unavailability.LoadFailed(message(failure)))
            return
        }
        groups = share.groups
        if (!share.hasSelectionVocabulary) {
            vocabulary = emptyList()
            phase = Phase.Unavailable(Unavailability.NoVocabulary)
            return
        }
        vocabulary = share.leaves.filter(leafShown)
        adoptNames(share)
        // Without the saved choice one can still choose.
        adopt(tryOrNull { profiles.fetch() })
        phase = Phase.Ready
    }

    /** What the server no longer knows is dropped, and the page says how much. */
    private fun adopt(profile: SavedReportProfile?) {
        hasSavedProfile = profile != null
        if (profile == null) {
            chosen = emptySet()
            return
        }
        format = profile.format
        rangeDays = profile.rangeDays
        includeCharts = profile.includeCharts
        val kept = profile.leaves.filter { it in vocabulary }
        chosen = kept.toSet()
        droppedLeaves = profile.leaves.filter { it !in vocabulary }
        notice = if (droppedLeaves.isEmpty()) null else Notice.DroppedRetiredLeaves(count = droppedLeaves.size)
    }

    fun toggle(leaf: String) {
        if (leaf in chosen) chosen = chosen - leaf else if (leaf in vocabulary) chosen = chosen + leaf
        notice = null
    }

    fun isChosen(leaf: String): Boolean = leaf in chosen

    /** Exactly these, as far as the server knows them. */
    fun choose(leaves: Iterable<String>) {
        chosen = leaves.filter { it in vocabulary }.toSet()
        notice = null
    }

    /** Allowed: a report without health data. */
    fun selectNone() = choose(emptyList())

    fun clearNotice() {
        notice = null
    }

    suspend fun save() {
        if (!isReady) return
        isSaving = true
        saveError = null
        try {
            adopt(profiles.replace(SavedReportProfile(currentSelection, format, rangeDays, includeCharts)))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (failure is ReportSelectionError.UnknownLeaves) rebuildFromCapabilities(refusing = failure.ids.toSet())
            else saveError = message(failure)
        } finally {
            isSaving = false
        }
    }

    /** True: the choice is smaller now and the export may be tried once more. */
    suspend fun handleExportFailure(error: Throwable): Boolean {
        if (HealthRecordExportError.mapped(error) != HealthRecordExportError.UnknownLeaf) return false
        rebuildFromCapabilities()
        return true
    }

    /** Never more than before. [refusing] are the ones the server names itself: its list may still have them. */
    suspend fun rebuildFromCapabilities(refusing: Set<String> = emptySet()) {
        val share = tryOrNull { capabilities.fetch() }?.share
        if (share == null || !share.hasSelectionVocabulary) {
            phase = Phase.Unavailable(Unavailability.NoVocabulary)
            return
        }
        vocabulary = share.leaves.filter { leafShown(it) && it !in refusing }
        adoptNames(share)
        groups = share.groups
        droppedLeaves = (chosen - vocabulary.toSet()).sorted()
        chosen = chosen intersect vocabulary.toSet()
        phase = Phase.Ready
        notice = Notice.RebuiltFromCapabilities
    }

    override fun clearOnLogout() {
        phase = Phase.Idle
        vocabulary = emptyList()
        groups = emptyList()
        chosen = emptySet()
        hasSavedProfile = false
        notice = null
        droppedLeaves = emptyList()
        labels = emptyMap()
        labelsLanguage = null
        saveError = null
        isSaving = false
        format = ReportFormat.pdf
        rangeDays = 90
        includeCharts = true
    }

    private fun message(`for`: Exception): String =
        (`for` as? HLError)?.userFacingDescription ?: localized("Couldn't load the selection. Please try again.")
}
