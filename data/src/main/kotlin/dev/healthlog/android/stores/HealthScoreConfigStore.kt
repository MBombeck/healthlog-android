package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.HealthScoreBreadthReason
import dev.healthlog.android.models.HealthScoreConfig
import dev.healthlog.android.models.HealthScoreConfigErrorCode
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The choice of pillars, kept apart from what is saved until someone saves it. */
class HealthScoreConfigStore(private val repo: HealthScoreConfigRepository) : LogoutClearable {
    var config: HealthScoreConfig? by mutableStateOf(null)
        private set
    var selection by mutableStateOf(emptySet<HealthScorePillar>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var outcome: SaveOutcome by mutableStateOf(SaveOutcome.Idle)
        private set

    sealed interface SaveOutcome {
        data object Idle : SaveOutcome
        data object Saved : SaveOutcome
        data class Refused(val reason: HealthScoreBreadthReason) : SaveOutcome
        data class Failed(val message: String) : SaveOutcome
    }

    /** What the server names, in the order of the app; one it alone knows comes last. */
    val offeredPillars: List<HealthScorePillar>
        get() {
            val config = config ?: return HealthScorePillar.known
            val served = (config.pillars + config.excludedPillars).filter { it !in HealthScorePillar.retired }
            if (served.isEmpty()) return HealthScorePillar.known
            return (HealthScorePillar.known.filter { it in served } + served).distinct()
        }
    val hasChanges: Boolean
        get() = config?.let { selection != it.pillars.toSet() } ?: false

    suspend fun load() {
        isLoading = true
        loadFailed = false
        try {
            adopt(repo.fetch())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            loadFailed = config == null
            if (config != null && error is HLError) outcome = SaveOutcome.Failed(error.userFacingDescription)
        } finally {
            isLoading = false
        }
    }

    fun toggle(pillar: HealthScorePillar, isOn: Boolean) {
        selection = if (isOn) selection + pillar else selection - pillar
        outcome = SaveOutcome.Idle
    }

    fun isOn(pillar: HealthScorePillar): Boolean = pillar in selection

    suspend fun save() {
        if (isSaving) return
        isSaving = true
        outcome = SaveOutcome.Idle
        try {
            adopt(repo.update(offeredPillars.filter { it in selection }))
            outcome = SaveOutcome.Saved
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: HLError) {
            outcome = outcome(`for` = error)
        } catch (_: Exception) {
            outcome = SaveOutcome.Failed(localized("Couldn't save your selection. Please try again."))
        } finally {
            isSaving = false
        }
    }

    private fun outcome(`for`: HLError): SaveOutcome =
        if (`for` is HLError.RefusedWithReason && `for`.code == HealthScoreConfigErrorCode.tooNarrow) {
            SaveOutcome.Refused(HealthScoreBreadthReason.of(`for`.reason))
        } else {
            SaveOutcome.Failed(`for`.userFacingDescription)
        }

    private fun adopt(fresh: HealthScoreConfig) {
        config = fresh
        selection = fresh.pillars.toSet()
        loadFailed = false
    }

    override fun clearOnLogout() {
        config = null
        selection = emptySet()
        loadFailed = false
        isLoading = false
        isSaving = false
        outcome = SaveOutcome.Idle
    }
}
