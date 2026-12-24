package dev.healthlog.android.stores

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.recentAll
import dev.healthlog.android.repositories.series
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The pages opened most. They read the same thirty days. */
internal val prefetchSeriesKinds: List<MetricKind> = listOf(MetricKind.bloodPressure, MetricKind.weight, MetricKind.pulse)
internal const val prefetchSeriesDays = 30
private const val prefetchFanoutConcurrency = 4

/** What a start with a session reads ahead. All of it in one place, so the requests of a start can be counted. */
suspend fun AppContainer.warmCachesAfterLaunch() {
    prefetchTopMetricsSeries()
    insightsPrefetch.warm()
    // The scores at the head of Insights stand in its first frame. Read from the phone, nobody is asked.
    overview.derivedInsightsStore.restoreFromCache()
}

/** Nobody waits for it, and a failure is told by the page that needs the answer. */
fun AppContainer.prefetchTopMetricsSeries() {
    val places = Semaphore(prefetchFanoutConcurrency)
    fun read(ahead: suspend () -> Unit) = background.launch { places.withPermit { tryOrNull { ahead() } } }
    for (kind in prefetchSeriesKinds) read { measurementsRepo.series(kind, days = prefetchSeriesDays) }
    read { measurementsRepo.recentAll(limit = 400) }
}

// inlined: makeMetricInsights: metricInsightsRepo and insightsPrefetch in AppContainer
// omitted: preWarmAvatarOnLaunch: the picture of the account, with the settings
