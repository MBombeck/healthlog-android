package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.SameTimeBaselineType
import dev.healthlog.android.models.ScoreDayPoint
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.models.of
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.screens.insights.IntradayDays
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** The scores and bands at the head of Insights. What is stored of today is drawn at once, and asked for again while it waits for the night. */
class DerivedInsightsStore(
    private val repo: DerivedMetricsRepository,
    /** Milliseconds. */
    private val pollDelay: Long = revalidatePollDelay,
) : LogoutClearable {
    var metrics: List<DerivedMetricDTO> by mutableStateOf(emptyList())
        private set

    /** [restoreFromCache] fills [metrics] without it. */
    var hasLoaded by mutableStateOf(false)
        private set
    var launchRevalidation: Job? = null
        private set

    /** The latest answer for each type, out of [metrics]: the pager builds the neighbours of the page on screen, and with one place the steps would show the figures beside them. */
    var sameTimeBaselines: Map<SameTimeBaselineType, DerivedMetricDTO> by mutableStateOf(emptyMap())
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** The server is still working one out. */
    var warming by mutableStateOf(false)
        private set
    private var revalidatePolls = 0
    private var revalidateTask: Job? = null

    /** Only what has a value, in the order of the page. */
    val presentable: List<DerivedMetricDTO>
        get() = metrics.filter { it.isOK && it.value != null }
            .sortedBy { metric -> surfacedMetrics.indexOf(metric.metric).let { if (it < 0) Int.MAX_VALUE else it } }

    /** Before anybody opens Insights: reads the phone, asks nobody, unless today's scores are still missing. */
    suspend fun restoreFromCache() {
        if (metrics.isNotEmpty() || hasLoaded) return
        val cached = repo.cachedBatch(surfacedMetrics)
        if (cached.isNullOrEmpty() || metrics.isNotEmpty() || hasLoaded) return
        metrics = cached
        if (cached.none { it.awaitsTodaysScore }) return
        launchRevalidation?.cancel()
        launchRevalidation = Task { load() }
    }

    suspend fun load(force: Boolean = false) {
        hasLoaded = true
        isLoading = true
        try {
            if (metrics.isEmpty()) repo.cachedBatch(surfacedMetrics)?.ifEmpty { null }?.let { if (metrics.isEmpty()) metrics = it }
            // It failed and nothing of today is stored: what is there stays.
            val fresh = repo.fetchBatchIfAnswered(surfacedMetrics, forceRevalidate = force) ?: return
            if (fresh != metrics) metrics = fresh
            if (fresh.any { it.revalidating == true } && revalidatePolls < maxRevalidatePolls) {
                revalidatePolls += 1
                warming = true
                val previous = revalidateTask
                revalidateTask = Task {
                    delay(pollDelay)
                    load()
                }
                previous?.cancel()
            } else {
                warming = false
                revalidatePolls = 0
                // Settled: nobody asks again. The task that brought this answer ends by itself.
                revalidateTask?.takeIf { it !== currentCoroutineContext()[Job] }?.cancel()
                revalidateTask = null
            }
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load(force = true)

    /**
     * Asks every time; how often a page that comes back does is its own matter.
     * A route the server does not have clears the place. A read without an
     * answer keeps what is there while it is of today. True when the server answered.
     */
    suspend fun loadSameTimeBaseline(type: SameTimeBaselineType = SameTimeBaselineType.default): Boolean = try {
        val answer = repo.fetchSameTimeBaseline(type)
        sameTimeBaselines = if (answer == null) sameTimeBaselines - type else sameTimeBaselines + (type to answer)
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        val arrived = LoadFreshness.arrived(despite = error)
        if (arrived || sameTimeBaselines[type]?.let { isOfToday(it) } == false) sameTimeBaselines = sameTimeBaselines - type
        arrived
    }

    suspend fun fetchSingle(metric: String): DerivedMetricDTO? = tryOrNull { repo.fetch(metric = metric) }

    suspend fun fetchDetail(metric: String, day: String?): ScoreDetail? = tryOrNull { repo.fetchDetail(metric = metric, day = day) }

    suspend fun scoreHistory(score: String, days: Int): List<ScoreDayPoint>? = tryOrNull { repo.scoreHistory(score = score, days = days) }

    override fun clearOnLogout() {
        revalidateTask?.cancel()
        revalidateTask = null
        launchRevalidation?.cancel()
        launchRevalidation = null
        revalidatePolls = 0
        warming = false
        metrics = emptyList()
        hasLoaded = false
        isLoading = false
        sameTimeBaselines = emptyMap()
    }

    companion object {
        /** Whether an answer may stand through a read without one: its figures are of the running day in its own zone. A gate names no figure of a day. */
        internal fun isOfToday(held: DerivedMetricDTO, now: Instant = HLClock.now()): Boolean {
            val value = held.value ?: return true
            val zone = value.timezone?.let { tryOrNull { ZoneId.of(it) } } ?: return false
            return value.dateKey == IntradayDays.dayKey(zone, now)
        }

        /** In the order of the page. The day of several signs is a count and no score. */
        val surfacedMetrics: List<String> = listOf(
            "READINESS", "SLEEP_SCORE", "RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE", "FITNESS_AGE", "COINCIDENT_DEVIATION",
            "VASCULAR_AGE_DELTA", "HRV_BALANCE",
        )
        private const val maxRevalidatePolls = 3

        /** Milliseconds. */
        private const val revalidatePollDelay = 4000L
    }
}
// inlined: sameTimeBaseline, sameTimeBaselineSettled: one per metric since build 365
