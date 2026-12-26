package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.DailyBriefing
import dev.healthlog.android.models.DailyBriefingEmptyState
import dev.healthlog.android.models.DailyBriefingRead
import dev.healthlog.android.models.DashboardBriefingRenderPolicy
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.Recommendation
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.repositories.generateBriefing
import dev.healthlog.android.repositories.readBriefing
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * The briefing of today. Opening a page only ever reads it. When the server
 * is writing one, it is asked again a few times and only while somebody looks;
 * writing a new one is a button.
 */
class DailyBriefingStore(private val repo: InsightsRepository, private val swr: SWRCoordinator? = null) : LogoutClearable {
    var response: AIInsightResponse? by mutableStateOf(null)
        private set
    var read: DailyBriefingRead? by mutableStateOf(null)
        private set
    var isGenerating by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    var lastUpdatedAt: Instant? by mutableStateOf(null)
        private set

    /** Null: no question. False: nothing is asked. */
    var consentGate: (() -> Boolean)? = null

    /** Whether text of a model may be shown at all. */
    var briefingAvailable: (() -> Boolean)? = null
    var snapshotFetch: (suspend () -> DashboardSnapshotBriefing?)? = null
    var profileTimeZoneProvider: () -> ZoneId = { HLClock.zone() }
    var snapshotBriefing: DashboardSnapshotBriefing? by mutableStateOf(null)
        private set

    /** Two minutes in all. */
    var revalidationDelays: List<Double> = listOf(10.0, 20.0, 30.0, 60.0)
    var sleep: suspend (seconds: Double) -> Unit = { delay((it * 1000).toLong()) }
    var now: () -> Instant = { HLClock.now() }
    private var loadedDayKey: String? = null
    private var lastReadAt: Instant? = null
    private var pollTask: Job? = null

    /** It was asked often enough. "Being prepared" is no longer true then. */
    var pollBudgetSpent by mutableStateOf(false)
        private set
    private var visibleSurfaces = 0
    private var lastStaleCheckAt: Instant? = null

    private fun briefingDayKey(): String = MedicationDayKey.string(`for` = now(), timeZone = profileTimeZoneProvider())
    private fun isConsentGateOpen(): Boolean = consentGate?.invoke() ?: true

    private fun admitsBriefing(): Boolean {
        if (briefingAvailable?.invoke() ?: true) return true
        response = null
        isShowingStaleCache = false
        return false
    }

    /** What the home page has of it. A failure keeps what is there. */
    suspend fun loadSnapshotBriefing() {
        val fetch = snapshotFetch ?: return
        tryOrNull { fetch() }?.let { snapshotBriefing = it }
    }

    suspend fun load(force: Boolean = false) {
        try {
            loadSnapshotBriefing()
            if (!admitsBriefing() || !isConsentGateOpen()) return
            val day = briefingDayKey()
            if (loadedDayKey != null && loadedDayKey != day) dropVisibleRead()
            val swr = swr
            if (swr == null) {
                isLoading = true
                error = null
                readOnce()
                isLoading = false
                return followUpIfRevalidating()
            }
            var servedUnsettledCache = false
            swr.observe<DailyBriefingRead>(CacheKey.DailyBriefing(day), forceRevalidate = force) { repo.readBriefing() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> {
                        isLoading = true
                        error = null
                    }
                    is SWRState.Cached -> {
                        adopt(state.value, day)
                        isShowingStaleCache = true
                        isLoading = false
                        // What cannot be shown is no answer for a whole day. One that was held back is.
                        servedUnsettledCache = !state.value.isWithheld && (state.value.revalidating || !state.value.isRenderable)
                    }
                    is SWRState.Fresh -> {
                        adopt(state.value, day)
                        isShowingStaleCache = false
                        isLoading = false
                        error = null
                        servedUnsettledCache = false
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let {
                            adopt(it, day)
                            isShowingStaleCache = true
                        }
                        if (!state.error.isUnanswered) dropVisibleRead()
                        isLoading = false
                        error = state.error
                    }
                }
            }
            if (servedUnsettledCache && !force) readOnce()
            followUpIfRevalidating()
        } finally {
            if (isLoading) StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.loadInterrupted, StoreEffectDiagnostics.Store.dailyBriefing)
            isLoading = false
        }
    }

    /** On a new day, or a quarter of an hour after the last attempt, answered or not. */
    suspend fun refreshIfStale(minimumInterval: Double = 15.0 * 60) {
        val dayChanged = loadedDayKey != null && loadedDayKey != briefingDayKey()
        val last = listOfNotNull(lastReadAt, lastStaleCheckAt).maxOrNull()
        val aged = last?.let { now().timeIntervalSince(it) >= minimumInterval } ?: true
        if (!dayChanged && !aged) return
        lastStaleCheckAt = now()
        pollBudgetSpent = false
        load(force = true)
    }

    /** The one way that lets the server write. Somebody pressed the button. */
    suspend fun refresh() {
        if (!admitsBriefing() || !isConsentGateOpen() || isGenerating) return
        pollBudgetSpent = false
        isGenerating = true
        isLoading = true
        error = null
        try {
            val generated = DailyBriefingRead(insights = repo.generateBriefing(force = true))
            adopt(generated, briefingDayKey())
            isShowingStaleCache = false
            swr?.writeThrough(CacheKey.DailyBriefing(briefingDayKey()), generated)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val err = failure.asHLError()
            error = err
            if (serverMayStillBeGenerating(err)) startRevalidationPolling()
        } finally {
            isLoading = false
            isGenerating = false
        }
    }

    private suspend fun readOnce() {
        try {
            val fresh = repo.readBriefing()
            adopt(fresh, briefingDayKey())
            isShowingStaleCache = false
            error = null
            swr?.writeThrough(CacheKey.DailyBriefing(briefingDayKey()), fresh)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        }
    }

    private fun adopt(value: DailyBriefingRead, day: String) {
        read = value
        response = value.insights
        lastUpdatedAt = now()
        lastReadAt = now()
        loadedDayKey = day
    }

    private fun dropVisibleRead() {
        pollTask?.cancel()
        pollTask = null
        pollBudgetSpent = false
        read = null
        response = null
        isShowingStaleCache = false
    }

    private fun followUpIfRevalidating() {
        if (read?.awaitsBriefing == true && !pollBudgetSpent) startRevalidationPolling()
    }

    private fun startRevalidationPolling() {
        if (pollTask != null) return
        pollTask = Task {
            fun stillAwaited() = read?.let { it.awaitsBriefing && !it.generationFailed } ?: false
            for (seconds in revalidationDelays) {
                sleep(seconds)
                if (visibleSurfaces == 0) break
                readOnce()
                if (!stillAwaited()) break
            }
            pollTask = null
            if (visibleSurfaces > 0 && stillAwaited()) pollBudgetSpent = true
        }
    }

    /** Told when a page with the briefing appears. */
    internal var onSurfaceAppeared: () -> Unit = {}

    /** A page with the briefing is there: what the server is writing is followed again. */
    fun surfaceAppeared() {
        onSurfaceAppeared()
        visibleSurfaces += 1
        followUpIfRevalidating()
    }

    fun surfaceDisappeared() {
        visibleSurfaces = maxOf(0, visibleSurfaces - 1)
    }

    /** For tests. */
    suspend fun awaitRevalidation() {
        pollTask?.join()
    }

    override fun clearOnLogout() {
        dropVisibleRead()
        loadedDayKey = null
        lastReadAt = null
        lastStaleCheckAt = null
        visibleSurfaces = 0
        error = null
        lastUpdatedAt = null
        isLoading = false
        isGenerating = false
        snapshotBriefing = null
    }

    // MARK: What the page reads

    val briefing: DailyBriefing?
        get() = response?.dailyBriefing ?: snapshotBriefing?.deliverableBriefing

    val snapshotRenderPolicy: DashboardBriefingRenderPolicy?
        get() = snapshotBriefing?.renderPolicy

    /** The time to write beside an old one. */
    val staleBriefingAsOf: Instant?
        get() = (snapshotRenderPolicy as? DashboardBriefingRenderPolicy.Prose)?.takeIf { it.stale && response?.dailyBriefing == null }?.asOf

    val isServerBriefingUnavailable: Boolean
        get() = snapshotRenderPolicy == DashboardBriefingRenderPolicy.DeterministicFallback

    /** Null while there is a text, before the first read, and where nobody writes one. */
    val emptyState: DailyBriefingEmptyState?
        get() {
            val read = read ?: return null
            return when {
                paragraphContent != null -> null
                isGenerating -> DailyBriefingEmptyState.Preparing
                read.hasProvider == false -> null
                read.isWithheld -> DailyBriefingEmptyState.Withheld
                read.generationFailed -> DailyBriefingEmptyState.Failed(read.generationFailureClass)
                read.revalidating && !pollBudgetSpent -> DailyBriefingEmptyState.Preparing
                else -> DailyBriefingEmptyState.None
            }
        }

    val hasNoProvider: Boolean
        get() = read?.hasProvider == false || isServerBriefingUnavailable

    val summary: String?
        get() = response?.summary?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    val paragraphContent: String?
        get() = DailyBriefingRead.renderableText(briefing = briefing, summary = response?.summary)

    val isUsingSummaryFallback: Boolean
        get() = briefing == null && summary != null

    val providerLabel: String?
        get() = response?.providerLabel

    val sortedRecommendations: List<Recommendation>
        get() = response?.recommendations.orEmpty().sortedByDescending { it.severity.sortRank }

    private companion object {
        /** The connection says nothing about the server, which goes on writing. */
        fun serverMayStillBeGenerating(error: HLError): Boolean = error == HLError.Offline ||
            error == HLError.Network(HLError.Underlying.Timeout) || error == HLError.Network(HLError.Underlying.ConnectionLost)
    }
}
