package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.takeWhile

/** The tiles of the start page. What a tile shows comes from the summary, whether it has readings from [metricStates], which the page of the kind reads as well. */
class DashboardStore(
    private val repo: DashboardRepository,
    private val swr: SWRCoordinator? = null,
    /** Without it, in tests, every effect counts. */
    private val authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry? = null,
    private val userIDProvider: (() -> String?)? = null,
) : LogoutClearable {
    private var summaryState: DashboardSummary? by mutableStateOf(null)
    var summary: DashboardSummary?
        get() = summaryState
        internal set(value) {
            summaryState = value
            // The tile of the BMI is a card of the summary and moves with every new one.
            syncBMITileStateWithSummary()
        }
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    var lastUpdatedAt: Instant? by mutableStateOf(null)
        private set

    /** Filled by [refreshMetricStates]. Until then the summary alone says what a tile has. */
    var metricStates: Map<MetricKind, MetricDataState> by mutableStateOf(emptyMap())
        internal set

    /** When the last read for the tiles ended, well or not. An empty tile goes a moment after it. */
    var fanOutSettledAt: Instant? by mutableStateOf(null)
        internal set

    /** Moves once that moment is over, so the page looks again: nothing else changes then. */
    var policyTick by mutableIntStateOf(0)
        internal set
    internal var scheduledPolicyTickAt: Instant? = null
    internal var policyTickTask: Job? = null

    /** What the placeholders were made from. Every later summary gets them as well, or a tile would vanish between two reads. */
    internal var synthesisLayout: DashboardWidgetLayout? = null

    /** The zone of the account: the summary of yesterday must not say "all taken" for today. */
    var profileTimeZoneProvider: () -> ZoneId = { HLClock.zone() }

    /** Name and unit of a kind. They stand beside the colours in `:designsystem`, and `:app` hands them in. */
    var tileNames: (MetricKind) -> TileNames = { TileNames(title = it.rawValue, unit = it.unit) }

    data class TileNames(val title: String, val unit: String)

    internal val dashboardSummaryKey: CacheKey
        get() = CacheKey.DashboardSummary(day = MedicationDayKey.string(timeZone = profileTimeZoneProvider()))

    /** Who is signed in when some work begins. Null: nobody, and the work does not start. */
    internal fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? {
        val ownerID = userIDProvider?.invoke()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
        val registry = authenticatedSessionRegistry
            ?: return AuthenticatedSessionLease(ownerID = ownerID ?: "_anonymous", generation = 0L, current = { true })
        return ownerID?.let { registry.capture(ownerID = it) }
    }

    internal suspend fun authenticatedEffectIsCurrent(sessionLease: AuthenticatedSessionLease?): Boolean = sessionLease?.isCurrent() == true

    /** [force] asks the server although a fresh answer is stored. */
    suspend fun load(force: Boolean = false) {
        val sessionLease = captureAuthenticatedSessionLease()
        if (sessionLease == null) {
            StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseUnavailable, StoreEffectDiagnostics.Store.dashboard)
            return
        }
        try {
            if (swr == null) loadDirect(sessionLease) else load(swr, force, sessionLease)
        } finally {
            // No way out leaves the page loading. The one of an earlier account says nothing.
            if (sessionLease.ownsRegistryGeneration) isLoading = false
        }
    }

    private suspend fun load(swr: SWRCoordinator, force: Boolean, sessionLease: AuthenticatedSessionLease) {
        swr.observe<DashboardSummary>(dashboardSummaryKey, forceRevalidate = force) { repo.summary() }.takeWhile {
            authenticatedEffectIsCurrent(sessionLease).also { current ->
                if (!current) StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseRetired, StoreEffectDiagnostics.Store.dashboard)
            }
        }.collect { state ->
            when (state) {
                is SWRState.Empty -> {
                    isLoading = true
                    error = null
                }
                is SWRState.Cached -> {
                    assignSummaryIfChanged(state.value)
                    lastUpdatedAt = HLClock.now()
                    isShowingStaleCache = true
                    isLoading = false
                }
                is SWRState.Fresh -> {
                    assignSummaryIfChanged(state.value)
                    lastUpdatedAt = HLClock.now()
                    isShowingStaleCache = false
                    isLoading = false
                    error = null
                }
                is SWRState.Failed -> {
                    state.lastKnown?.let {
                        assignSummaryIfChanged(it)
                        isShowingStaleCache = true
                    }
                    if (!state.error.isUnanswered) {
                        summary = null
                        isShowingStaleCache = false
                    }
                    isLoading = false
                    error = state.error
                }
            }
        }
    }

    /** The same answer draws nothing anew, so the page keeps its place. */
    private fun assignSummaryIfChanged(value: DashboardSummary) {
        val merged = withSynthesisedTiles(value)
        if (summary != merged) summary = merged
    }

    /** Without a cache, in tests. */
    private suspend fun loadDirect(sessionLease: AuthenticatedSessionLease) {
        isLoading = true
        error = null
        try {
            sessionLease.requireCurrent()
            val value = repo.summary()
            if (!authenticatedEffectIsCurrent(sessionLease)) return
            summary = withSynthesisedTiles(value)
            lastUpdatedAt = HLClock.now()
            isShowingStaleCache = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (authenticatedEffectIsCurrent(sessionLease)) error = failure.asHLError()
        }
    }

    suspend fun refresh(force: Boolean = false) = load(force = force)

    override fun clearOnLogout() {
        policyTickTask?.cancel()
        policyTickTask = null
        metricStates = emptyMap()
        summary = null
        error = null
        isLoading = false
        lastUpdatedAt = null
        isShowingStaleCache = false
        fanOutSettledAt = null
        scheduledPolicyTickAt = null
        policyTick = 0
        synthesisLayout = null
    }

    companion object
}

// omitted: seedSummaryForTesting: tests answer the request
// inlined: assignDirectSummaryIfCurrent: the lines after the request in loadDirect
