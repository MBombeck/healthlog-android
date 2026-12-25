package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.layout.layout
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.screens.dashboard.tiles.DashboardHRVTileSource
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.ModuleGate

/** Which tiles stand on the page and in what order. The caller's composition reads the stores and follows them. */
class DashboardMetricOrdering(
    private val store: DashboardStore,
    private val layoutStore: DashboardLayoutStore,
    private val moduleGate: ModuleGate?,
    private val family: RecoveryInsightsDTO?,
) {
    fun moduleDisabledMetricKinds(): Set<MetricKind> = moduleGate?.dashboardDisabledMetricKinds().orEmpty()

    fun orderedMetrics(metrics: List<DashboardMetric>, digest: ComprehensiveDigest?): List<DashboardMetric> = orderedSlots(metrics, digest).map { it.metric }

    /**
     * Every tile with the row of the layout that owns it: "Remove from Home"
     * acts on that row and not on what the tile shows. A tile the layout does
     * not know stands at the end. [includingEmpty] keeps the ones without a value.
     */
    fun orderedSlots(metrics: List<DashboardMetric>, digest: ComprehensiveDigest?, includingEmpty: Boolean = false): List<DashboardPulseTileSource.Slot> {
        val lookup = layoutStore.widgetOrderLookup
        val disabled = moduleDisabledMetricKinds()
        val pulseTileVisible = MetricKind.pulse !in disabled &&
            DashboardWidgetId.id(forMetricKind = MetricKind.pulse)?.let { lookup.visibilityById[it] != false } ?: true
        // Read so that the page asks again once the moment for empty tiles is over.
        store.policyTick
        return DashboardPulseTileSource.slots(
            `for` = metrics,
            digest = digest,
            restingState = store.metricStates[MetricKind.restingHeartRate],
            pulseTileVisible = pulseTileVisible,
            hrvMeasure = hrvMeasure(disabled),
        ).mapNotNull { slot ->
            if (slot.layoutKind in disabled || slot.metric.kind in disabled) return@mapNotNull null
            val widgetId = DashboardWidgetId.id(forMetricKind = slot.layoutKind) ?: return@mapNotNull Int.MAX_VALUE to slot
            if (lookup.visibilityById[widgetId] == false) return@mapNotNull null
            // What was just put on the page stays, also before it has a value.
            val isUserPinned = widgetId in layoutStore.recentlyPinnedIds
            if (!includingEmpty && !isUserPinned && hides(slot.metric)) return@mapNotNull null
            (lookup.orderById[widgetId] ?: Int.MAX_VALUE) to slot
        }.sortedBy { it.first }.map { it.second }
    }

    /** The charts below the tiles, whatever the tiles' own switches say. With a resting heart rate alone it stands for the pulse. */
    fun chartSlots(metrics: List<DashboardMetric>, digest: ComprehensiveDigest?): List<DashboardPulseTileSource.Slot> {
        val disabled = moduleDisabledMetricKinds()
        store.policyTick
        val available = mutableMapOf<MetricKind, DashboardPulseTileSource.Slot>()
        val slots = DashboardPulseTileSource.slots(
            `for` = metrics,
            digest = digest,
            restingState = store.metricStates[MetricKind.restingHeartRate],
            pulseTileVisible = true,
            hrvMeasure = hrvMeasure(disabled),
        )
        for (slot in slots) {
            if (slot.layoutKind in disabled || slot.metric.kind in disabled || hides(slot.metric)) continue
            available.putIfAbsent(slot.layoutKind, slot)
        }
        available[MetricKind.restingHeartRate]?.let { available.putIfAbsent(MetricKind.pulse, DashboardPulseTileSource.Slot(MetricKind.pulse, it.metric)) }
        return DashboardHomeCharts.ordered(widgets = layoutStore.layout.widgets, available = available)
    }

    private fun hides(metric: DashboardMetric): Boolean =
        DashboardEmptyTilePolicy.shouldAutoHide(metric, states = store.metricStates, fanOutSettledAt = store.fanOutSettledAt)

    private fun hrvMeasure(blocked: Set<MetricKind>): MetricKind =
        DashboardHRVTileSource.measure(family = family, rmssdState = store.metricStates[MetricKind.hrvRMSSD], blocked = blocked)

    companion object {
        /** The "Medications" switch of the page. A layout without the row shows them. */
        fun medicationsTileVisible(layoutStore: DashboardLayoutStore): Boolean =
            layoutStore.layout.widgets.firstOrNull { it.id == DashboardWidgetId.medications }?.effectiveTileVisible ?: true

        /** The empty grid is the person's own doing. */
        fun hasUserHiddenAllMetricTiles(layoutStore: DashboardLayoutStore): Boolean {
            val rows = layoutStore.layout.widgets.filter { DashboardWidgetId.metricKind(forId = it.id) != null }
            return rows.isNotEmpty() && rows.none { it.effectiveTileVisible }
        }
    }
}
