package dev.healthlog.android.screens.charts

import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.isPending

/**
 * Which face the chart card shows. Points decide first, whatever the load is
 * doing. Then a load under way, then its error. "No data yet" is only what is
 * left: a load that ended without points and without an error.
 */
enum class ChartCardPhase {
    chart,
    singlePoint,
    loading,
    failed,
    empty,
    ;

    companion object {
        fun resolve(pointCount: Int, dataState: MetricDataState, isLoading: Boolean, hasError: Boolean): ChartCardPhase = when {
            pointCount >= 2 -> chart
            pointCount == 1 -> singlePoint
            isLoading -> loading
            hasError -> failed
            // Nothing asked yet: the page starts the load in the same frame.
            dataState.isPending -> loading
            else -> empty
        }
    }
}
