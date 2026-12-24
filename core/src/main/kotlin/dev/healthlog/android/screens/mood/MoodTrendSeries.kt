package dev.healthlog.android.screens.mood

import dev.healthlog.android.util.Calendar
import java.time.Instant

/** The lines of the trend, calculated once and not at every drawing. */
data class MoodTrendSeries(
    /** One point per day, the oldest first. */
    val daily: List<Point>,
    /** The mean of the last seven days at each point. */
    val movingAverage: List<Point>,
    val mean: Double?,
) {
    data class Point(val date: Instant, val score: Double) {
        val id: Instant
            get() = date
    }

    companion object {
        val empty = MoodTrendSeries(emptyList(), emptyList(), mean = null)

        /** Swift: `init(entries:calendar:)`. */
        fun of(entries: List<MoodTrendChart.Entry>, calendar: Calendar): MoodTrendSeries {
            val daily = entries.groupBy { calendar.startOfDay(it.date) }
                .map { (day, entries) -> Point(day, entries.sumOf { it.score }.toDouble() / entries.size) }
                .sortedBy { it.date }
            return MoodTrendSeries(daily, movingAverage(daily, calendar), mean = daily.takeIf { it.isNotEmpty() }?.map { it.score }?.average())
        }

        /** Nothing below seven days, and no point whose week holds fewer than four. */
        fun movingAverage(series: List<Point>, calendar: Calendar): List<Point> {
            if (series.size < 7) return emptyList()
            val result = mutableListOf<Point>()
            var lower = 0
            var sum = 0.0
            for ((index, point) in series.withIndex()) {
                sum += point.score
                val windowStart = calendar.dateByAddingDays(-6, to = point.date)
                while (series[lower].date < windowStart) {
                    sum -= series[lower].score
                    lower += 1
                }
                val count = index - lower + 1
                if (count >= 4) result += Point(point.date, sum / count)
            }
            return result
        }
    }
}
