package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource

/** Which metrics of the start page have no value to show, for the line at the end of the grid. */
object DashboardEmptyValues {
    /** Whether the tile would stand with a dash for good. One that still loads, or whose load failed, is not called empty. */
    fun isEmpty(metric: DashboardMetric, state: MetricDataState?, liveTodaySteps: Double? = null): Boolean {
        if (state !is MetricDataState.Empty) return false
        return when (metric.kind) {
            // The tile of the sleep reads the last night of the summary, not the state.
            MetricKind.sleep -> metric.latestValue == null
            // Steps walked today are a value, whatever the server holds.
            MetricKind.steps -> liveTodaySteps == null
            else -> true
        }
    }

    /** The tiles that stay in the grid. While the line stands ([isSummedUp]) the empty ones leave it. */
    fun standing(
        slots: List<DashboardPulseTileSource.Slot>,
        states: Map<MetricKind, MetricDataState>,
        liveTodaySteps: Double? = null,
        isSummedUp: Boolean,
    ): List<DashboardPulseTileSource.Slot> =
        if (isSummedUp) slots.filter { !isEmpty(it.metric, state = states[it.metric.kind], liveTodaySteps = liveTodaySteps) } else slots

    /** What the line names, in the order given, each once. */
    fun missing(slots: List<DashboardPulseTileSource.Slot>, states: Map<MetricKind, MetricDataState>, liveTodaySteps: Double? = null): List<MetricKind> =
        slots.filter { isEmpty(it.metric, state = states[it.metric.kind], liveTodaySteps = liveTodaySteps) }.map { it.metric.kind }.distinct()
}
