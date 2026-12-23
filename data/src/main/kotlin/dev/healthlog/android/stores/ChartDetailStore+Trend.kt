package dev.healthlog.android.stores

import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.TrendSlope
import dev.healthlog.android.util.localized

enum class TrendWindow {
    week,
    month,
    quarter,
    ;

    val shortLabel: String
        get() = when (this) {
            week -> localized("7d")
            month -> localized("30d")
            quarter -> localized("90d")
        }
}

val ChartDetailStore.trendSlopes: List<Pair<TrendWindow, TrendSlope>>
    get() = ChartDetailStore.trendSlopes(from = metricSummary)

/** 7, 30 and 90 days. One without a direction is no trend, not a flat one. */
fun ChartDetailStore.Companion.trendSlopes(from: MetricSummary?): List<Pair<TrendWindow, TrendSlope>> = listOfNotNull(
    from?.slope7?.let { TrendWindow.week to it },
    from?.slope30?.let { TrendWindow.month to it },
    from?.slope90?.let { TrendWindow.quarter to it },
).filter { it.second.direction != null }

/** Null in the first year. */
val ChartDetailStore.avg30LastYear: Double?
    get() = metricSummary?.avg30LastYear

val ChartDetailStore.deltaVsLastYear: Double?
    get() = ChartDetailStore.deltaVsLastYear(from = metricSummary)

fun ChartDetailStore.Companion.deltaVsLastYear(from: MetricSummary?): Double? {
    val lastYear = from?.avg30LastYear ?: return null
    return (from.avg30 ?: from.latest)?.minus(lastYear)
}
