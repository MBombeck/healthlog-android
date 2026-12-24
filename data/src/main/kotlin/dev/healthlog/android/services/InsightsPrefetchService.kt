package dev.healthlog.android.services

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Reads what the server writes once a day at the start and on every return, so
 * that Insights opens with it. The targets are asked for by the page that needs
 * them, and the briefing by its own store, which knows whether somebody agreed.
 */
class InsightsPrefetchService(
    private val metricInsightsRepo: MetricInsightsRepository,
    /** Without a session or a network there is nobody to ask. Looked at every time. */
    private val shouldWarm: suspend () -> Boolean,
    private val resolveLocale: () -> String = { AppLanguage.current.serverCode },
) {
    /** The start and the first return come together: the second one does nothing. */
    private val inFlight = AtomicBoolean(false)

    fun warm(): Job = Task { warmAndAwait() }

    /** One failure leaves the others alone. */
    suspend fun warmAndAwait() {
        if (!inFlight.compareAndSet(false, true)) return
        try {
            if (!shouldWarm()) {
                HLLog.api.info("InsightsPrefetch.warm skipped, backend unavailable")
                return
            }
            val locale = resolveLocale()
            coroutineScope {
                launch { tryOrNull { metricInsightsRepo.comprehensiveDigest() } }
                for (metric in statusMetrics) launch { tryOrNull { metricInsightsRepo.fetch(metric, locale = locale) } }
            }
        } finally {
            inFlight.set(false)
        }
    }

    companion object {
        /** The ones with a route of their own, as in `MetricInsightsRepository`. */
        val statusMetrics: List<MetricKind> = listOf(MetricKind.bloodPressure, MetricKind.weight, MetricKind.pulse, MetricKind.bmi)
    }
}
