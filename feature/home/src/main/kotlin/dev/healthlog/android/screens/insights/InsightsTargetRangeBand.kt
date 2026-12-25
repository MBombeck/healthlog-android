package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.RangeBand
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitDisplayTransform
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.transform
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.rounded

object InsightsTargetRangeBand {
    /** Null without a range, without enough days or without any. The share is the server's own count. */
    fun rangeBand(
        range: InsightsTargetsResponseDTO.TargetItem.Range?,
        insufficient: Boolean,
        daysInRange30d: Int,
        daysLogged30d: Int,
        unit: String,
        type: String,
        units: UnitPreferences,
    ): RangeBand? {
        if (range == null || insufficient || daysLogged30d <= 0) return null
        val display = TargetUnitDisplay(type = type, serverUnit = unit, units = units)
        return RangeBand(
            lowerLabel = display.bound(range.min),
            upperLabel = display.bound(range.max),
            pctInRange = (daysInRange30d.coerceIn(0, daysLogged30d).toDouble() / daysLogged30d * 100).rounded().toInt(),
            unit = display.unit.ifEmpty { null },
        )
    }
}

/**
 * A target in the unit of the account. The numbers of the wire are canonical,
 * while the unit beside a glucose target already is the account's, so for
 * whatever is converted the name comes from the conversion.
 */
class TargetUnitDisplay(type: String, serverUnit: String, units: UnitPreferences) {
    val transform: UnitDisplayTransform = kind(forTargetType = type)?.let { units.transform(it) } ?: UnitDisplayTransform.identity
    val unit: String = transform.suffix ?: serverUnit

    /** The most places of a bound. */
    val decimals: Int = when (type) {
        "ACTIVITY_STEPS", "PULSE", "RESTING_HR", "MEDICATION_COMPLIANCE" -> 0
        else -> transform.fractionDigits?.coerceAtLeast(0) ?: 1
    }

    fun value(canonical: Double): Double = transform.display(canonical)

    /** "120", never "120.0". */
    fun bound(canonical: Double): String {
        val displayed = value(canonical)
        return if (displayed.isFinite()) HLValueFormat.number(displayed, fractionDigits = 0..decimals) else emDashPlaceholder
    }

    companion object {
        /** Glucose comes per context, and all of them follow the one unit. */
        fun kind(forTargetType: String): MetricKind? = when {
            forTargetType == "BLOOD_GLUCOSE" || forTargetType.startsWith("BLOOD_GLUCOSE_") -> MetricKind.glucose
            else -> when (forTargetType) {
                "WEIGHT" -> MetricKind.weight
                "TOTAL_BODY_WATER" -> MetricKind.bodyWater
                "BONE_MASS" -> MetricKind.boneMass
                "BODY_TEMPERATURE" -> MetricKind.bodyTemperature
                "WAIST_CIRCUMFERENCE" -> MetricKind.waistCircumference
                else -> null
            }
        }
    }
}
