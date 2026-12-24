package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CorrelationDiscoveryResponse
import dev.healthlog.android.models.CorrelationPattern
import dev.healthlog.android.models.DiscoveredCorrelation
import dev.healthlog.android.repositories.CorrelationsDiscoveryRepository
import dev.healthlog.android.repositories.PatternsRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** What goes along with what, and which of it the person called not relevant. */
class CorrelationsDiscoveryStore(private val repo: CorrelationsDiscoveryRepository, private val patterns: PatternsRepository) : LogoutClearable {
    var response: CorrelationDiscoveryResponse? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** It failed and there is nothing to show. */
    var loadFailed by mutableStateOf(false)
        private set
    var actionError: String? by mutableStateOf(null)
        private set
    var pendingIDs: Set<String> by mutableStateOf(emptySet())
        private set

    /** Put away in this session, and brought back by the server because the numbers changed. The card says so. */
    var resurfacedIDs: Set<String> by mutableStateOf(emptySet())
        private set
    private var dismissedThisSession: Set<String> = emptySet()
    private var ledger: List<CorrelationPattern>? = null

    /** In the order of the server. */
    val presentable: List<DiscoveredCorrelation>
        get() = response?.discovered.orEmpty().filter { !it.isDismissed }

    /** They stay in reach, so the word can be taken back. */
    val dismissedPairs: List<DiscoveredCorrelation>
        get() = response?.discovered.orEmpty().filter { it.isDismissed }

    val hasContent: Boolean
        get() = !response?.discovered.isNullOrEmpty()

    /** An empty answer keeps what is there. */
    suspend fun load() = read { repo.fetch() ?: response }

    /** The block goes when the server switched it off meanwhile. */
    suspend fun refresh() = read { repo.fetch() }

    private suspend fun read(fetch: suspend () -> CorrelationDiscoveryResponse?) {
        isLoading = true
        try {
            apply(fetch())
            loadFailed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            loadFailed = response == null
        } finally {
            isLoading = false
        }
    }

    override fun clearOnLogout() {
        response = null
        isLoading = false
        loadFailed = false
        actionError = null
        pendingIDs = emptySet()
        dismissedThisSession = emptySet()
        resurfacedIDs = emptySet()
        ledger = null
    }

    private fun apply(fresh: CorrelationDiscoveryResponse?) {
        val back = fresh?.discovered.orEmpty().filter { it.id in dismissedThisSession && !it.isDismissed }.map { it.id }.toSet()
        dismissedThisSession = dismissedThisSession - back
        resurfacedIDs = resurfacedIDs + back
        response = fresh
    }

    /** At once here. What the server settles on counts, and a failure puts everything back. */
    suspend fun setDismissed(dismissed: Boolean, `for`: DiscoveredCorrelation) {
        val id = `for`.id
        actionError = null
        if (response == null || id in pendingIDs) return
        val patternId = resolvePatternId(`for`)
        if (patternId == null) {
            actionError = localized("This relationship can’t be updated right now.")
            return
        }
        // Taken after the lookup, so a read that came in meanwhile is what a failure goes back to.
        val snapshot = response ?: return
        pendingIDs = pendingIDs + id
        applyDismissed(dismissed, to = id)
        try {
            val settled = patterns.setDismissed(dismissed, patternId = patternId)
            applyDismissed(settled.dismissed, to = id)
            if (settled.dismissed) resurfacedIDs = resurfacedIDs - id
            dismissedThisSession = if (settled.dismissed) dismissedThisSession + id else dismissedThisSession - id
            // The stored answer still says the old word.
            repo.invalidateCache()
        } catch (cancellation: CancellationException) {
            // Not after a sign-out: it empties the list of what is on its way.
            if (id in pendingIDs) response = snapshot
            throw cancellation
        } catch (failure: Exception) {
            response = snapshot
            actionError = message(`for` = failure)
        } finally {
            pendingIDs = pendingIDs - id
        }
    }

    private fun applyDismissed(dismissed: Boolean, to: String) {
        val current = response ?: return
        response = current.copy(discovered = current.discovered.map { if (it.id == to) it.copy(dismissed = dismissed) else it })
    }

    /** The answer names it, or an older one is looked up once. */
    private suspend fun resolvePatternId(`for`: DiscoveredCorrelation): String? {
        `for`.patternId?.let { return it }
        val known = ledger ?: tryOrNull { patterns.fetch() }.orEmpty().also { ledger = it }
        return known.firstOrNull { it.matches(factorKey = `for`.behaviour, outcomeKey = `for`.outcome, lagDays = `for`.lagDays) }?.id
    }

    private fun message(`for`: Exception): String =
        if (`for` is HLError.Server && `for`.status == 404) localized("This relationship is no longer current, so it can’t be updated.")
        else localized("That couldn’t be saved just now — nothing was changed.")
}
