package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.InjectionSiteEffectiveSet
import dev.healthlog.android.models.Medication
import dev.healthlog.android.repositories.InjectionSitePrefsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * The places that are excluded for every medication. Read at most once a
 * minute. Before the first answer, and after a failed one, nothing is excluded:
 * a place that may be used must never be missing from the picker.
 */
class InjectionSitePrefsStore(private val repo: InjectionSitePrefsRepository) : LogoutClearable {
    var excluded: List<InjectionSite> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private var lastFetchedAt: Instant? = null

    suspend fun refresh(force: Boolean = false) {
        val last = lastFetchedAt
        if (!force && last != null && HLClock.now().timeIntervalSince(last) < staleAfter) return
        isLoading = true
        error = null
        try {
            excluded = repo.fetch()
            lastFetchedAt = HLClock.now()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    fun isExcluded(site: InjectionSite): Boolean = site in excluded

    /** At once, and back again when the server refuses. */
    suspend fun toggle(site: InjectionSite) {
        val previous = excluded
        val next = if (site in previous) previous - site else previous + site
        excluded = InjectionSite.serverCases.filter { it in next }
        error = null
        try {
            excluded = repo.update(excluded = excluded)
            lastFetchedAt = HLClock.now()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val mapped = failure.asHLError()
            if (mapped.shouldPersistToOutbox) return
            error = mapped
            excluded = previous
        }
    }

    fun clearError() {
        error = null
    }

    fun effectiveAllowed(`for`: List<InjectionSite>): List<InjectionSite> =
        InjectionSiteEffectiveSet.effective(allowed = `for`, globalExcluded = excluded)

    /** What the picker shows for [medication]. */
    fun offeredSites(`for`: Medication): List<InjectionSite> = effectiveAllowed(`for` = `for`.allowedInjectionSites)

    override fun clearOnLogout() {
        excluded = emptyList()
        isLoading = false
        error = null
        lastFetchedAt = null
    }

    private companion object {
        /** Seconds. */
        const val staleAfter = 60.0
    }
}
// omitted: offeredInjectionSites: the list the server works out comes with `Medication` of iOS 1.7.3
