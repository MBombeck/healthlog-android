package dev.healthlog.android.util

import dev.healthlog.android.models.SeriesPoint
import java.time.DayOfWeek
import java.time.Instant
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** Means per day or week, for a chart over a year and longer. */
object SeriesDownsampler {
    enum class Bucket { day, week }

    fun recommendedBucket(forRangeDays: Int, pointCount: Int): Bucket? = when {
        // Up to 90 days every reading is worth seeing.
        forRangeDays <= 90 -> null
        forRangeDays <= 365 -> if (pointCount > 500) Bucket.day else null
        else -> if (pointCount > 1500) Bucket.week else Bucket.day
    }

    fun aggregate(
        points: List<SeriesPoint>,
        by: Bucket,
        calendar: Calendar = Calendar(HLClock.zone()),
        firstDay: DayOfWeek = HLWeekStart.bucketFirstDay(),
    ): List<SeriesPoint> {
        val prefix = if (by == Bucket.day) "agg-d" else "agg-w"
        return points.groupBy { bucketStart(it.at, by, calendar, firstDay) }.toSortedMap().map { (key, bucketPoints) ->
            val secondaries = bucketPoints.mapNotNull { it.secondary }
            SeriesPoint(
                id = "$prefix-${key.epochSecond}",
                at = key,
                value = bucketPoints.map { it.value }.fold(0.0, Double::plus) / bucketPoints.size,
                secondary = if (secondaries.isEmpty()) null else secondaries.fold(0.0, Double::plus) / secondaries.size,
            )
        }
    }

    fun downsampleIfNeeded(
        points: List<SeriesPoint>,
        rangeDays: Int,
        calendar: Calendar = Calendar(HLClock.zone()),
    ): List<SeriesPoint> {
        val bucket = recommendedBucket(rangeDays, points.size) ?: return points
        return aggregate(points, by = bucket, calendar = calendar)
    }

    private fun bucketStart(of: Instant, bucket: Bucket, calendar: Calendar, firstDay: DayOfWeek): Instant {
        if (bucket == Bucket.day) return calendar.startOfDay(of)
        return calendar.day(of).with(TemporalAdjusters.previousOrSame(firstDay)).atStartOfDay(calendar.timeZone).toInstant()
    }
}

/**
 * `HLWeekStart.bucketCalendar` in Swift: the day a week of a chart begins with
 * is the one the server cuts its weeks at. A server that does not say so
 * leaves it to the language of the device.
 */
fun HLWeekStart.Companion.bucketFirstDay(defaults: UserDefaults = UserDefaults.standard): DayOfWeek =
    bucketFirstWeekday(defaults)?.let { DayOfWeek.of((it + 5) % 7 + 1) } ?: WeekFields.of(Locale.getDefault()).firstDayOfWeek
