package dev.healthlog.android.util

import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import java.time.ZoneId

/**
 * The figures under a chart. Mean and median count one value per day, so a busy
 * day does not weigh more; minimum and maximum are real readings.
 */
data class SeriesDayStats(
    val primary: Component?,
    /** The diastolic half, null for every other kind. */
    val secondary: Component?,
) {
    data class Component(
        val min: Double,
        val max: Double,
        val mean: Double,
        val median: Double,
        /** Days with a value. */
        val count: Int,
    ) {
        val seriesStats: SeriesStats
            get() = SeriesStats(mean = mean, min = min, max = max, stdDev = 0.0, count = count)
    }

    companion object {
        /** [perPoint] counts every point for itself: a night and a nap of one day are two. */
        operator fun invoke(points: List<SeriesPoint>, timeZone: ZoneId, perPoint: Boolean = false): SeriesDayStats {
            val primaryByDay = mutableMapOf<Any, MutableList<Double>>()
            val secondaryByDay = mutableMapOf<Any, MutableList<Double>>()
            for (point in points) {
                // A value of a whole day knows which one, also after it was put on a day of this device.
                val day = if (perPoint) point.at else point.dayKey ?: ProfileDay.key(point.at, timeZone)
                if (point.value.isFinite()) primaryByDay.getOrPut(day) { mutableListOf() } += point.value
                if (point.secondary != null && point.secondary.isFinite()) {
                    secondaryByDay.getOrPut(day) { mutableListOf() } += point.secondary
                }
            }
            return SeriesDayStats(primary = component(primaryByDay.values), secondary = component(secondaryByDay.values))
        }

        private fun mean(values: List<Double>): Double = values.reduce(Double::plus) / values.size

        private fun component(byDay: Collection<List<Double>>): Component? {
            if (byDay.isEmpty()) return null
            val readings = byDay.flatten()
            val sorted = byDay.map { mean(it) }.sorted()
            val mid = sorted.size / 2
            val median = if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
            return Component(min = readings.min(), max = readings.max(), mean = mean(sorted), median = median, count = sorted.size)
        }
    }
}
