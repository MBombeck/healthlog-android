package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PulseMeasureRule

/**
 * Which heart rate stands in the place of the pulse. An account with a resting
 * heart rate sees that one, and its own tile steps aside so the number appears
 * once. From server 1.51 on the tile of the server says which it carries.
 */
object DashboardPulseTileSource {
    /** One tile on the page: [layoutKind] owns the place, [metric] is what it shows. */
    data class Slot(val layoutKind: MetricKind, val metric: DashboardMetric)

    /** The summaries decide alone once they are there. Before that a resting series that holds readings stands in. */
    fun hasRestingData(digest: ComprehensiveDigest?, restingState: MetricDataState? = null): Boolean {
        val summaries = digest?.summaries ?: return restingState is MetricDataState.Ready
        return (summaries["RESTING_HEART_RATE"]?.count ?: 0) > 0
    }

    /** In the order of the summary. With RMSSD as the measure of the account its tile stands in the place of the HRV and never has one of its own. */
    fun slots(
        `for`: List<DashboardMetric>,
        digest: ComprehensiveDigest?,
        restingState: MetricDataState? = null,
        pulseTileVisible: Boolean,
        hrvMeasure: MetricKind = MetricKind.hrv,
    ): List<Slot> {
        val rmssd = `for`.firstOrNull { it.kind == MetricKind.hrvRMSSD }
        return pulseSlots(`for`, digest, restingState, pulseTileVisible).mapNotNull { slot ->
            when (slot.metric.kind) {
                MetricKind.hrv -> if (hrvMeasure == MetricKind.hrvRMSSD) rmssd?.let { Slot(MetricKind.hrv, it) } else slot
                MetricKind.hrvRMSSD -> null
                else -> slot
            }
        }
    }

    private fun pulseSlots(
        `for`: List<DashboardMetric>,
        digest: ComprehensiveDigest?,
        restingState: MetricDataState?,
        pulseTileVisible: Boolean,
    ): List<Slot> {
        val identity = `for`.map { Slot(it.kind, it) }
        val pulse = `for`.firstOrNull { it.kind == MetricKind.pulse }
        if (!pulseTileVisible || pulse == null) return identity
        val shown = if (PulseMeasureRule.shownKind(of = pulse) == MetricKind.restingHeartRate) {
            // The server filled the tile with the resting heart rate and said so.
            PulseMeasureRule.tile(pulse)
        } else {
            if (!hasRestingData(digest, restingState)) return identity
            `for`.firstOrNull { it.kind == MetricKind.restingHeartRate } ?: return identity
        }
        return `for`.mapNotNull { metric ->
            when (metric.kind) {
                MetricKind.pulse -> Slot(MetricKind.pulse, shown)
                MetricKind.restingHeartRate -> null
                else -> Slot(metric.kind, metric)
            }
        }
    }

    /** A tuple in Swift. */
    data class TileRow(val kind: MetricKind, val order: Int)

    /** The rows whose tiles need a value: every visible one, and with the pulse the resting heart rate, with the HRV its RMSSD, whatever their own rows say. */
    fun tileRows(`in`: DashboardWidgetLayout): List<TileRow> {
        val rows = `in`.widgets.mapNotNull { widget ->
            if (!widget.effectiveTileVisible) null else DashboardWidgetId.metricKind(forId = widget.id)?.let { TileRow(it, widget.order) }
        }.toMutableList()
        if (rows.any { it.kind == MetricKind.pulse } && rows.none { it.kind == MetricKind.restingHeartRate }) {
            val order = `in`.widgets.firstOrNull { DashboardWidgetId.metricKind(forId = it.id) == MetricKind.restingHeartRate }?.order
            rows += TileRow(MetricKind.restingHeartRate, order ?: Int.MAX_VALUE)
        }
        rows.firstOrNull { it.kind == MetricKind.hrv }?.let { rows += TileRow(MetricKind.hrvRMSSD, it.order) }
        return rows
    }
}
