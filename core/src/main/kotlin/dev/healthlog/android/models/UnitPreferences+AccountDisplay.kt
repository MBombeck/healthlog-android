package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.safeServerInt
import dev.healthlog.android.util.safeServerIntString

// The one place that knows how a stored value becomes the number and the unit
// the account reads. On a metric account every new family stays as it is:
// metres stay metres.

data class UnitDisplayTransform(
    /** `display = canonical * factor + offset` */
    val factor: Double,
    /** For an absolute value only. A difference takes the factor alone. */
    val offset: Double = 0.0,
    /** Null keeps the kind's own unit. */
    val suffix: String?,
    /** Null leaves the places to the surface. */
    val fractionDigits: Int?,
) {
    val rescales: Boolean
        get() = factor != 1.0 || offset != 0.0

    fun display(canonical: Double): Double = if (rescales) canonical * factor + offset else canonical

    fun displayDelta(canonicalDelta: Double): Double = if (rescales) canonicalDelta * factor else canonicalDelta

    fun canonical(fromDisplayed: Double): Double = if (rescales) (fromDisplayed - offset) / factor else fromDisplayed

    /** The value as text, null when the places are left to the surface. */
    fun formatted(canonical: Double): String? {
        if (fractionDigits == null) return null
        val value = display(canonical)
        if (!value.isFinite()) return emDashPlaceholder
        return if (fractionDigits == 0) value.safeServerIntString() else HLNumberFormat.decimal(value, fractionDigits)
    }

    companion object {
        val identity = UnitDisplayTransform(factor = 1.0, offset = 0.0, suffix = null, fractionDigits = null)
    }
}

internal val UnitPreferences.Companion.cmToIn: Double
    get() = 0.393700787402
internal val UnitPreferences.Companion.metresToMiles: Double
    get() = 0.000621371192237
internal val UnitPreferences.Companion.metresPerSecondToMph: Double
    get() = 2.2369362920544

/** Kilojoules in a kilocalorie. */
val UnitPreferences.Companion.kilojoulesPerKilocalorie: Double
    get() = 4.184

fun UnitPreferences.transform(`for`: UnitFamily): UnitDisplayTransform {
    val imperial = system == HLUnitPreference.imperial
    return when (`for`) {
        UnitFamily.weight -> when (weight) {
            WeightUnit.kg -> UnitDisplayTransform(factor = 1.0, suffix = WeightUnit.kg.unitSuffix, fractionDigits = 1)
            WeightUnit.lb -> UnitDisplayTransform(factor = UnitPreferences.kgToLb, suffix = WeightUnit.lb.unitSuffix, fractionDigits = 1)
        }
        UnitFamily.bloodPressure -> when (bloodPressure) {
            BloodPressureUnit.mmHg -> UnitDisplayTransform(factor = 1.0, suffix = BloodPressureUnit.mmHg.unitSuffix, fractionDigits = 0)
            BloodPressureUnit.kPa ->
                UnitDisplayTransform(factor = UnitPreferences.mmHgToKPa, suffix = BloodPressureUnit.kPa.unitSuffix, fractionDigits = 1)
        }
        UnitFamily.glucose -> when (glucose) {
            GlucoseUnit.mgdL -> UnitDisplayTransform(factor = 1.0, suffix = GlucoseUnit.mgdL.unitSuffix, fractionDigits = 0)
            GlucoseUnit.mmolL ->
                UnitDisplayTransform(factor = UnitPreferences.mgdLToMmolL, suffix = GlucoseUnit.mmolL.unitSuffix, fractionDigits = 1)
        }
        UnitFamily.temperature ->
            if (imperial) UnitDisplayTransform(factor = 1.8, offset = 32.0, suffix = "°F", fractionDigits = 1) else UnitDisplayTransform.identity
        // One degree more is 1.8 °F more, never 33.8.
        UnitFamily.temperatureDeviation ->
            if (imperial) UnitDisplayTransform(factor = 1.8, suffix = "°F", fractionDigits = null) else UnitDisplayTransform.identity
        UnitFamily.circumference ->
            if (imperial) UnitDisplayTransform(factor = UnitPreferences.cmToIn, suffix = "in", fractionDigits = 1) else UnitDisplayTransform.identity
        UnitFamily.distance ->
            if (imperial) {
                UnitDisplayTransform(factor = UnitPreferences.metresToMiles, suffix = "mi", fractionDigits = 2)
            } else {
                UnitDisplayTransform.identity
            }
        UnitFamily.speed ->
            if (imperial) {
                UnitDisplayTransform(factor = UnitPreferences.metresPerSecondToMph, suffix = "mph", fractionDigits = 1)
            } else {
                UnitDisplayTransform.identity
            }
        // Kilocalories for everybody, the server sends kilojoules.
        UnitFamily.energy ->
            UnitDisplayTransform(factor = 1 / UnitPreferences.kilojoulesPerKilocalorie, suffix = localized("kcal"), fractionDigits = 0)
        // The value as sent, the label names the scale.
        UnitFamily.strainScale ->
            UnitDisplayTransform(factor = 1.0, suffix = localized("metric.strain.ofTwentyOne"), fractionDigits = null)
    }
}

fun UnitPreferences.transform(`for`: MetricKind): UnitDisplayTransform =
    `for`.unitFamily?.let { transform(it) } ?: UnitDisplayTransform.identity

fun UnitPreferences.displayValue(canonical: Double, kind: MetricKind): Double = transform(kind).display(canonical)

/** A difference or the width of a band. */
fun UnitPreferences.displayDelta(canonicalDelta: Double, kind: MetricKind): Double = transform(kind).displayDelta(canonicalDelta)

fun UnitPreferences.canonicalValue(fromDisplayed: Double, kind: MetricKind): Double = transform(kind).canonical(fromDisplayed)

fun UnitPreferences.unitLabel(`for`: MetricKind): String = transform(`for`).suffix ?: `for`.unit

data class FeetAndInches(val feet: Int, val inches: Int)

/** Whole feet and inches, null for anything that is no height. */
fun UnitPreferences.Companion.feetAndInches(fromCentimetres: Double): FeetAndInches? {
    if (!fromCentimetres.isFinite() || fromCentimetres <= 0) return null
    val total = safeServerInt((fromCentimetres / 2.54).rounded())?.toInt() ?: return null
    return FeetAndInches(feet = total / 12, inches = total % 12)
}
