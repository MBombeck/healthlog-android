package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.observed
import kotlinx.coroutines.CancellationException

/** The five charts the web marks as well, and only on a server that says it has the route. */
internal fun drawsChartContext(kind: MetricKind, featureKeys: String?): Boolean =
    ServerFeatureKeys.isOpen(ServerFeatureKey.chartContext, stored = featureKeys) && when (kind) {
        MetricKind.bloodPressure, MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.weight, MetricKind.sleep -> true
        else -> false
    }

/**
 * What happened around the metric: medication, illness, cycle. A failed read
 * draws no marks and shows no error, the chart stands on its own. Returns
 * whether the read arrived.
 */
internal suspend fun InsightsMetricScreenState.loadChartContext(): Boolean {
    if (!drawsChartContext(kind, ServerFeatureKeys.observed.value)) {
        chartContext = null
        return true
    }
    return try {
        chartContext = services.chartContextRepo.fetch()
        true
    } catch (cancellation: CancellationException) {
        // The page went away; what it had stays.
        throw cancellation
    } catch (failure: HLError) {
        chartContext = null
        LoadFreshness.arrived(despite = failure)
    }
}

/** The marks appear as soon as the server has said that it has them. */
internal data class ChartContextLoadKey(val kind: MetricKind, val open: Boolean)

/** The marks as drawn: on the blood pressure the days of the watch's own notices as well, also without a mark of the server. */
internal val InsightsMetricScreenState.drawnChartContext: ChartContext?
    get() {
        val events = services.container?.overview?.rhythmEventsStore?.events
        if (kind != MetricKind.bloodPressure || events == null) return chartContext
        return ChartContext.adding(hypertensionNoticesFrom = events, to = chartContext)
    }
