package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.models.TimelineLabSeries
import dev.healthlog.android.models.TimelineValuePoint
import dev.healthlog.android.models.labs.LabRangeStatus
import kotlin.math.abs

/** Where a line comes from. */
enum class TimelineValueSource {
    /** A type of reading or the mood: the mean of each stretch. */
    measurement,

    /** A marker: every reading on its own day, never a mean. */
    lab,

    /** A symptom of one's own: means on the fixed scale from 0 to 10. */
    symptom,
}

/** The direction of the last step of a line. */
enum class TimelineTrend {
    rising,
    falling,
    steady,

    /** Fewer than two points. */
    unknown,
}

data class TimelinePlotPoint(
    /** The first day of the stretch, the day of a reading for a lab line. */
    val id: String,
    /** Where it stands on the axis, in days: the middle of its stretch. */
    val day: Double,
    val value: Double,
    /** A mean from fewer than three readings: drawn hollow. */
    val isThin: Boolean,
    /** A lab reading outside its reference range. */
    val isOutOfRange: Boolean,
)

/** One line as the board draws it. */
data class TimelineValueTrack(
    val id: String,
    val source: TimelineValueSource,
    val unit: String?,
    val points: List<TimelinePlotPoint>,
    /** Neighbouring stretches, each run one solid line. */
    val runs: List<List<TimelinePlotPoint>>,
    /** Short gaps, each a pair of real points with a dashed stroke between them. */
    val bridges: List<List<TimelinePlotPoint>>,
    /** From where to where the line is drawn. */
    val domain: ClosedFloatingPointRange<Double>,
    /** The reference range of a lab line, either end may be open. */
    val band: TimelineLabBand?,
    val trend: TimelineTrend,
) {
    /** The newest point inside the window. */
    val latest: TimelinePlotPoint?
        get() = points.lastOrNull()
    val isEmpty: Boolean
        get() = points.isEmpty()

    companion object {
        const val thinCount = 3

        /** The most missing stretches a dashed bridge spans: about six months, never more than a third of what the zoom shows. */
        fun maxBridgedGap(bucket: TimelineBucket): Int = when (bucket) {
            TimelineBucket.quarter -> 1
            TimelineBucket.month -> 2
            TimelineBucket.week -> 4
            TimelineBucket.day -> 3
        }

        // MARK: - Building

        /**
         * One point in the middle of every stretch that has a reading: solid where
         * stretches follow each other, dashed over a short gap, broken over a long
         * one. Nothing is made up between two real points.
         */
        fun meanTrack(
            key: String,
            source: TimelineValueSource,
            unit: String?,
            points: List<TimelineValuePoint>,
            bucket: TimelineBucket,
            window: TimelineWindow,
        ): TimelineValueTrack {
            // The server sends the oldest first: begin with the first one that can reach into the window (no stretch
            // is longer than 92 days) instead of walking through years with every frame of a zoom.
            val first = points.binarySearch { if ((it.day ?: Int.MIN_VALUE) >= window.from - 92) 1 else -1 }.let { -it - 1 }
            val inside = mutableListOf<Pair<Int, TimelineValuePoint>>()
            for (point in points.subList(first, points.size)) {
                val start = point.day ?: continue
                if (start > window.to) break
                if (!point.mean.isFinite() || TimelineDay.bucketAfter(start, bucket) <= window.from) continue
                inside += start to point
            }
            val plotted = inside.map { (start, point) ->
                val middle = (start.toDouble() + TimelineDay.bucketAfter(start, bucket)) / 2
                TimelinePlotPoint(
                    id = point.t, day = middle.coerceIn(window.from.toDouble(), (window.to + 1).toDouble()), value = point.mean,
                    isThin = point.count < thinCount, isOutOfRange = false,
                )
            }
            val runs = mutableListOf<List<TimelinePlotPoint>>()
            val bridges = mutableListOf<List<TimelinePlotPoint>>()
            var current = mutableListOf<TimelinePlotPoint>()
            plotted.forEachIndexed { index, point ->
                if (index > 0) {
                    val missing = TimelineDay.bucketIndex(inside[index].first, bucket) - TimelineDay.bucketIndex(inside[index - 1].first, bucket) - 1
                    if (missing != 0) {
                        if (current.size > 1) runs += current
                        if (missing <= maxBridgedGap(bucket)) bridges += listOf(plotted[index - 1], point)
                        current = mutableListOf()
                    }
                }
                current += point
            }
            if (current.size > 1) runs += current
            val domain = if (source == TimelineValueSource.symptom) 0.0..10.0 else paddedDomain(plotted.map { it.value })
            return TimelineValueTrack(key, source, unit, plotted, runs, bridges, domain, band = null, trend = trend(plotted, domain))
        }

        /** A point for each reading on its day, joined in the order of time. The domain holds the reference range too, so a reading outside it reads as outside at a glance. */
        fun labTrack(series: TimelineLabSeries, window: TimelineWindow): TimelineValueTrack {
            val points = series.points.mapNotNull { point ->
                val day = TimelineDay.number(point.date)?.takeIf { window.contains(it) && point.value.isFinite() } ?: return@mapNotNull null
                TimelinePlotPoint(
                    id = point.id, day = day + 0.5, value = point.value, isThin = false,
                    isOutOfRange = point.rangeStatus == LabRangeStatus.above || point.rangeStatus == LabRangeStatus.below,
                )
            }
            val band = series.band?.takeUnless { it.isEmpty }
            val domain = paddedDomain(points.map { it.value } + listOfNotNull(band?.low, band?.high))
            return TimelineValueTrack(
                id = series.key, source = TimelineValueSource.lab, unit = series.unit, points = points,
                runs = if (points.size > 1) listOf(points) else emptyList(), bridges = emptyList(), domain = domain, band = band, trend = trend(points, domain),
            )
        }

        /** Room above and below, so a line never sits on the edge of its row; a single value still gets a span to stand in. */
        fun paddedDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
            val low = values.minOrNull() ?: return 0.0..1.0
            val high = values.max()
            val pad = if (high > low) maxOf((high - low) * 0.12, abs(high) * 0.01) else maxOf(abs(high) * 0.1, 1.0)
            return (low - pad)..(high + pad)
        }

        /** Up or down when the last step moves more than a twentieth of the extent, steady otherwise. */
        fun trend(points: List<TimelinePlotPoint>, domain: ClosedFloatingPointRange<Double>): TimelineTrend {
            if (points.size < 2) return TimelineTrend.unknown
            val step = points[points.size - 1].value - points[points.size - 2].value
            val threshold = (domain.endInclusive - domain.start) / 20
            return when {
                step > threshold -> TimelineTrend.rising
                -step > threshold -> TimelineTrend.falling
                else -> TimelineTrend.steady
            }
        }
    }
}
// inlined: partitioningIndex: binarySearch, which says where the first match would stand
