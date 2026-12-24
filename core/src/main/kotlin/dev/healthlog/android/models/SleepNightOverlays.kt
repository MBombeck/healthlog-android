package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.serialization.Serializable

/** What else was measured in the night, on one grid of times, to be drawn over the stages. */
@Serializable(with = SleepNightOverlays.Serializer::class)
data class SleepNightOverlays(val from: Instant, val to: Instant, val bucketMinutes: Int, val metrics: List<SleepNightOverlayMetric>) {
    /** With a course: each has a switch under the night. */
    val lines: List<SleepNightOverlayMetric>
        get() = metrics.filter { it.points.isNotEmpty() }

    /** With one value for the night: a number, never a line. */
    val nightValues: List<SleepNightOverlayMetric>
        get() = metrics.filter { it.points.isEmpty() && it.nightValue != null }

    internal object Serializer : HandWrittenCodable<SleepNightOverlays>("SleepNightOverlays") {
        override fun init(c: KeyedDecodingContainer) = SleepNightOverlays(
            from = c.decodeDate("from"),
            to = c.decodeDate("to"),
            bucketMinutes = c.decode<Int>("bucketMinutes"),
            metrics = c.decodeLossyArray<SleepNightOverlayMetric>("metrics"),
        )
    }
}

enum class SleepNightOverlayKind(override val rawValue: String) : RawRepresentable {
    pulse("pulse"),
    hrv("hrv"),
    respiration("respiration"),
    spo2("spo2"),
    skinTemperature("skinTemperature"),
    roomTemperature("roomTemperature"),
}

@Serializable(with = SleepNightOverlayMetric.Serializer::class)
data class SleepNightOverlayMetric(
    val kind: SleepNightOverlayKind,
    /** The type of the readings, which decides what the number means. */
    val type: String,
    val unit: String,
    val source: String,
    /** A time without a point is a gap and no zero. */
    val points: List<Point>,
    val nightValue: Double?,
    val summary: Summary?,
) {
    val id: SleepNightOverlayKind
        get() = kind

    @Serializable
    data class Point(val at: WireDate, val value: Double, val min: Double, val max: Double)

    @Serializable
    data class Summary(val min: Double, val max: Double, val avg: Double)

    internal object Serializer : HandWrittenCodable<SleepNightOverlayMetric>("SleepNightOverlayMetric") {
        override fun init(c: KeyedDecodingContainer) = SleepNightOverlayMetric(
            kind = c.decodeRaw<SleepNightOverlayKind>("kind"),
            type = c.decode<String>("type"),
            unit = c.tryDecode<String>("unit") ?: "",
            source = c.tryDecode<String>("source") ?: "",
            points = c.lossy<Point>("points").filter { it.value.isFinite() },
            nightValue = c.tryDecode<Double>("nightValue")?.takeIf { it.isFinite() },
            summary = c.tryDecode<Summary>("summary"),
        )
    }
}

/** Which lines are drawn: two at most, and the phone remembers them. */
object SleepNightOverlaySelection {
    const val maximumLines = 2
    const val defaultsKey = "hl.sleep.night.overlayLines"

    /** Without unknown words and repeats, the last two of what is left. */
    fun decode(stored: String?): List<SleepNightOverlayKind> =
        stored.orEmpty().split(',').mapNotNull { SleepNightOverlayKind.entries.fromRawValue(it) }.distinct().takeLast(maximumLines)

    fun encode(kinds: List<SleepNightOverlayKind>): String = kinds.joinToString(",") { it.rawValue }

    /** The chosen ones this night has, in the order they were chosen. */
    fun shown(chosen: List<SleepNightOverlayKind>, overlays: SleepNightOverlays?): List<SleepNightOverlayKind> {
        val drawable = overlays?.lines.orEmpty().map { it.kind }.toSet()
        return chosen.filter { it in drawable }
    }

    /** A third one takes the place of the oldest. */
    fun toggled(
        kind: SleepNightOverlayKind,
        chosen: List<SleepNightOverlayKind>,
        shown: List<SleepNightOverlayKind>,
    ): List<SleepNightOverlayKind> {
        val others = chosen.filter { it != kind }
        return if (kind in shown) others else (others + kind).takeLast(maximumLines)
    }
}

/** One line ready to be drawn, in pieces between the gaps and on a scale of its own. */
data class SleepNightOverlayLine(
    val kind: SleepNightOverlayKind,
    val runs: List<List<Sample>>,
    /** With a margin, in the unit of the server. */
    val domain: ClosedFloatingPointRange<Double>,
) {
    data class Sample(val at: Instant, val value: Double)
}

/** How a line is put together, the same as on the web: a short gap is bridged, a long one breaks the line, and nothing leaves the night. */
object SleepNightOverlayGeometry {
    fun line(
        metric: SleepNightOverlayMetric,
        gridFrom: Instant,
        bucketMinutes: Int,
        sessionStart: Instant,
        sessionEnd: Instant,
    ): SleepNightOverlayLine? {
        val bucket = (maxOf(1, bucketMinutes) * 60).toDouble()
        val readings = mutableMapOf<Int, Double>()
        for (point in metric.points) {
            if (point.value.isFinite()) readings[(point.at.timeIntervalSince(gridFrom) / bucket).rounded().toInt()] = point.value
        }
        val indices = readings.keys.sorted()
        val lo = readings.values.minOrNull() ?: return null
        val hi = readings.values.maxOrNull() ?: return null
        val drawn = readings.toMutableMap()
        if (indices.size >= 2) {
            val steps = indices.zipWithNext { a, b -> (b - a).toDouble() }
            // Up to three times the usual distance of its points.
            val maxGap = maxOf(3.0, 3 * median(steps))
            for ((a, b) in indices.zipWithNext()) {
                if (b - a <= 1 || (b - a).toDouble() > maxGap) continue
                val va = readings.getValue(a)
                val vb = readings.getValue(b)
                for (k in a + 1 until b) drawn[k] = va + (vb - va) * (k - a).toDouble() / (b - a).toDouble()
            }
        }
        val runs = cut(drawn, gridFrom, bucket, start = sessionStart, end = sessionEnd)
        if (runs.isEmpty()) return null
        val pad = maxOf((hi - lo) * 0.15, abs(hi) * 0.02, 0.5)
        return SleepNightOverlayLine(kind = metric.kind, runs = runs, domain = (lo - pad)..(hi + pad))
    }

    /** Where a value stands between 0 and [height], so lines of two units share one drawing. */
    fun position(value: Double, `in`: ClosedFloatingPointRange<Double>, height: Double): Double {
        val span = `in`.endInclusive - `in`.start
        return if (span > 0) (value - `in`.start) / span * height else height / 2
    }

    private fun cut(
        drawn: Map<Int, Double>,
        gridFrom: Instant,
        bucket: Double,
        start: Instant,
        end: Instant,
    ): List<List<SleepNightOverlayLine.Sample>> {
        val first = ceil(start.timeIntervalSince(gridFrom) / bucket).toInt()
        val last = floor(end.timeIntervalSince(gridFrom) / bucket).toInt()
        val runs = mutableListOf<List<SleepNightOverlayLine.Sample>>()
        var run = mutableListOf<SleepNightOverlayLine.Sample>()

        // Between two points of the grid: on the straight line, where the line runs through both.
        fun edge(t: Instant): SleepNightOverlayLine.Sample? {
            val pos = t.timeIntervalSince(gridFrom) / bucket
            val a = drawn[floor(pos).toInt()] ?: return null
            val b = drawn[ceil(pos).toInt()] ?: return null
            return SleepNightOverlayLine.Sample(at = t, value = a + (b - a) * (pos - floor(pos)))
        }

        val lead = edge(start)
        if (lead != null && gridFrom.addingTimeInterval(first * bucket) != start) run += lead
        if (first <= last) {
            for (idx in maxOf(0, first)..maxOf(0, last)) {
                val value = drawn[idx]
                if (value != null) {
                    run += SleepNightOverlayLine.Sample(at = gridFrom.addingTimeInterval(idx * bucket), value = value)
                } else if (run.isNotEmpty()) {
                    runs += run
                    run = mutableListOf()
                }
            }
        }
        val tail = if (run.isEmpty()) null else edge(end)
        if (tail != null && run.last().at < end) run += tail
        if (run.isNotEmpty()) runs += run
        return runs
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }
}
