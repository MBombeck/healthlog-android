package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/** The health score: the number from the snapshot, its parts and its course when somebody opens it. */
class HealthScoreStore(internal val repo: AnalyticsRepository, internal val swr: SWRCoordinator? = null) : LogoutClearable {
    var score: HealthScore? by mutableStateOf(null)
        private set

    /** Told with every new score, also with none. */
    var onScoreDidChange: ((HealthScore?) -> Unit)? = null
    var lastFetched: Instant? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    private var analyticsPillarReport: HealthScorePillarReport? by mutableStateOf(null)
    private var analyticsPillarError: HLError? by mutableStateOf(null)

    /** From the snapshot where it has them, else from the older route. */
    val pillarReport: HealthScorePillarReport?
        get() = score?.pillars?.let { HealthScorePillarReport.ofSnapshot(it) } ?: analyticsPillarReport

    val pillarError: HLError?
        get() = if (score?.pillars == null) analyticsPillarError else null

    /** Oldest first. */
    var history: List<Double>? by mutableStateOf(null)
        private set
    private val detailFreshness = LoadFreshness()
    private var pillarsInFlight: Job? = null
    private var historyInFlight: Job? = null

    private fun assign(value: HealthScore?) {
        score = value
        onScoreDidChange?.invoke(value)
    }

    internal fun applyDismissedCompositionNotice() = assign(score?.withCompositionNoticeDismissed())

    suspend fun load() {
        try {
            val swr = swr
            if (swr == null) {
                isLoading = true
                error = null
                assign(repo.healthScore())
                lastFetched = HLClock.now()
                isShowingStaleCache = false
                return
            }
            swr.observe<HealthScore>(CacheKey.HealthScore) { repo.healthScore() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> {
                        isLoading = true
                        error = null
                    }
                    is SWRState.Cached -> {
                        assign(state.value)
                        lastFetched = HLClock.now()
                        isShowingStaleCache = true
                        isLoading = false
                    }
                    is SWRState.Fresh -> {
                        assign(state.value)
                        lastFetched = HLClock.now()
                        isShowingStaleCache = false
                        isLoading = false
                        error = null
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let {
                            assign(it)
                            isShowingStaleCache = true
                        }
                        if (!state.error.isUnanswered) {
                            // The page has no word for "old" beside a refusal.
                            assign(null)
                            isShowingStaleCache = false
                        }
                        isLoading = false
                        error = state.error
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            if (isLoading && swr != null) StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.loadInterrupted, StoreEffectDiagnostics.Store.healthScore)
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    /** The read belongs to the store: a page that is drawn anew joins it. A failure keeps the last parts, and the number stands on its own. */
    suspend fun loadPillars(force: Boolean = false) {
        if (score?.pillars != null) return
        pillarsInFlight?.let { return it.join() }
        if (!force && recentlyAsked("pillars")) return
        val task = Task {
            try {
                analyticsPillarReport = repo.healthScorePillars()
                analyticsPillarError = null
                detailFreshness.stamp("pillars")
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                analyticsPillarError = failure.asHLError()
                detailFreshness.stamp("pillars.failed", untilNetworkReturns = true)
            }
        }
        pillarsInFlight = task
        // Not after the `join`: it ends with the page that waits, and the handle would stay.
        task.invokeOnCompletion { if (pillarsInFlight === task) pillarsInFlight = null }
        task.join()
    }

    /** Answered a moment ago, or failed within the last half minute: a broken route is not asked at every look. */
    private fun recentlyAsked(key: String): Boolean = detailFreshness.isFresh(key) || detailFreshness.isFresh("$key.failed", within = 30.0)

    /** No course is better than a made-up one. */
    suspend fun loadHistory(force: Boolean = false) {
        historyInFlight?.let { return it.join() }
        if (!force && recentlyAsked("history")) return
        val task = Task {
            val course = tryOrNull { repo.healthScoreHistory(days = historyDays) }
            if (course != null) {
                history = course
                detailFreshness.stamp("history")
            } else {
                detailFreshness.stamp("history.failed", untilNetworkReturns = true)
            }
        }
        historyInFlight = task
        task.invokeOnCompletion { if (historyInFlight === task) historyInFlight = null }
        task.join()
    }

    override fun clearOnLogout() {
        detailFreshness.forgetAll()
        pillarsInFlight?.cancel()
        pillarsInFlight = null
        historyInFlight?.cancel()
        historyInFlight = null
        history = null
        analyticsPillarReport = null
        analyticsPillarError = null
        assign(null)
        lastFetched = null
        error = null
        isLoading = false
        isShowingStaleCache = false
    }

    companion object {
        const val historyDays = 30
    }
}

// inlined: analyticsRepository, swrCoordinator: repo and swr are visible in the module
// omitted: scoreAsOf: the age of the score on the watch
