package dev.healthlog.android.models

import dev.healthlog.android.util.rounded
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * A target in the unit of the account. Written back it is rounded to two
 * places, so 150 lb is 68.04 kg and 150 lb again. The bounds are rounded
 * inward: a value typed at the edge is never refused. With metric units nothing
 * is calculated at all.
 */
data class ThresholdUnitAdapter(
    val transform: UnitDisplayTransform,
    /** What every field says. */
    val unit: String,
) {
    val rescales: Boolean
        get() = transform.rescales

    fun toDisplay(canonical: Double): Double =
        if (rescales) round(transform.display(canonical), decimals = transform.fractionDigits ?: 1) else canonical

    fun toCanonical(displayed: Double): Double =
        if (rescales) round(transform.canonical(fromDisplayed = displayed), decimals = canonicalDecimals) else displayed

    fun bounds(canonical: ThresholdMetric.Bounds): ClosedFloatingPointRange<Double> {
        if (!rescales) return canonical.min..canonical.max
        val scale = 10.0.pow(transform.fractionDigits ?: 1)
        return ceil(transform.display(canonical.min) * scale) / scale..floor(transform.display(canonical.max) * scale) / scale
    }

    companion object {
        const val canonicalDecimals = 2

        private fun round(value: Double, decimals: Int): Double {
            val scale = 10.0.pow(decimals)
            return (value * scale).rounded() / scale
        }
    }
}

/** The kind whose unit it follows. Null for one that has the same unit everywhere. */
val ThresholdMetric.displayKind: MetricKind?
    get() = when (this) {
        ThresholdMetric.weight -> MetricKind.weight
        ThresholdMetric.totalBodyWater -> MetricKind.bodyWater
        ThresholdMetric.boneMass -> MetricKind.boneMass
        ThresholdMetric.bloodGlucoseFasting, ThresholdMetric.bloodGlucosePostprandial, ThresholdMetric.bloodGlucoseRandom,
        ThresholdMetric.bloodGlucoseBedtime,
        -> MetricKind.glucose
        ThresholdMetric.bloodPressureSys, ThresholdMetric.bloodPressureDia, ThresholdMetric.pulse, ThresholdMetric.bodyFat,
        ThresholdMetric.sleepDuration, ThresholdMetric.activitySteps, ThresholdMetric.oxygenSaturation,
        -> null
    }

fun ThresholdMetric.unitAdapter(units: UnitPreferences): ThresholdUnitAdapter {
    val transform = displayKind?.let { units.transform(`for` = it) } ?: UnitDisplayTransform.identity
    return ThresholdUnitAdapter(transform = transform, unit = transform.suffix ?: bounds.unit)
}
