package dev.healthlog.android.screens.charts

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.models.SeriesStats
import kotlin.math.sqrt

/** The arithmetic of the charts, without a view. */
object MetricChartMath {
    /** The server's name for the target of a kind. */
    fun targetType(`for`: MetricKind): String? = when (`for`) {
        MetricKind.weight -> "WEIGHT"
        MetricKind.pulse -> "PULSE"
        MetricKind.restingHeartRate -> "RESTING_HR"
        MetricKind.steps -> "ACTIVITY_STEPS"
        MetricKind.bodyFat -> "BODY_FAT"
        MetricKind.sleep -> "SLEEP_DURATION"
        MetricKind.bloodPressure -> "BLOOD_PRESSURE"
        else -> null
    }

    /** The target whose band may stand beside the kind's own values. The server's PULSE is the one at rest. */
    fun bandTargetType(`for`: MetricKind): String? = when (`for`) {
        MetricKind.pulse -> null
        MetricKind.restingHeartRate -> "PULSE"
        else -> targetType(`for`)
    }

    /** For kinds without a series of the server. */
    fun statsFor(points: List<SeriesPoint>): SeriesStats {
        val values = points.map { it.value }
        if (values.isEmpty()) return SeriesStats(mean = 0.0, min = 0.0, max = 0.0, stdDev = 0.0, count = 0)
        val mean = values.fold(0.0) { sum, value -> sum + value } / values.size
        val variance = values.fold(0.0) { sum, value -> sum + (value - mean) * (value - mean) } / values.size
        return SeriesStats(mean = mean, min = values.min(), max = values.max(), stdDev = sqrt(variance), count = values.size)
    }

    /** The ends of a logarithmic axis: never zero, with a twentieth of room. */
    fun logDomain(`for`: List<SeriesPoint>): ClosedFloatingPointRange<Double> {
        val positives = `for`.flatMap { listOfNotNull(it.value, it.secondary) }.filter { it > 0 }
        val lo = positives.minOrNull() ?: return 0.1..1.0
        val hi = positives.maxOrNull() ?: return 0.1..1.0
        val padded = lo * 0.95
        val top = hi * 1.05
        return padded..(if (top > padded) top else padded + 1)
    }

    /** From `MetricChartReferenceLines.swift`: the same, wide enough for every line. */
    fun logDomain(`for`: List<SeriesPoint>, including: List<SeriesReferenceLine>): ClosedFloatingPointRange<Double> {
        val base = logDomain(`for`)
        val values = including.map { it.value }.filter { it.isFinite() && it > 0 }
        val lo = values.minOrNull() ?: return base
        val hi = values.maxOrNull() ?: return base
        if (`for`.isEmpty()) return base
        val lower = minOf(base.start, lo * 0.95)
        val upper = maxOf(base.endInclusive, hi * 1.05)
        return lower..(if (upper > lower) upper else lower + 1)
    }
}
