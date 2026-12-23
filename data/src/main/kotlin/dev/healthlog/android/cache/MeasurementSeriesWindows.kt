package dev.healthlog.android.cache

import dev.healthlog.android.models.MetricKind

/** Every window a series is stored under. A write has to name each of them, for a row is found by its exact key only. */
object MeasurementSeriesWindows {
    /** The ranges of the charts, in days. */
    val chartRanges: List<Int> = listOf(1, 7, 30, 180, 365, 3650)
    val otherWindows: List<Int> = listOf(90)
    val all: List<Int> = (chartRanges + otherWindows).sorted()

    /** Any other window comes from the server each time. */
    fun isCached(days: Int): Boolean = days in all

    fun keys(kind: MetricKind): List<CacheKey> = all.map { CacheKey.MeasurementSeries(kind, days = it) }
}
