package dev.healthlog.android.screens.measure

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.MeasurementRanges
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.canonicalValue
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

// What is typed is in the unit of the account, what is stored is not. The way
// back uses the same transform as the way there, so the two can never drift.

/** Typed millimetres of mercury or kilopascals, in mmHg. */
fun UnitPreferences.canonicalBloodPressure(fromDisplayed: Double): Double = canonicalValue(fromDisplayed, kind = MetricKind.bloodPressure)

internal object MeasureEntryConversion {
    fun canonicalScalar(displayed: Double, kind: MetricKind, units: UnitPreferences): Double = units.canonicalValue(fromDisplayed = displayed, kind = kind)

    fun displayScalar(canonical: Double, kind: MetricKind, units: UnitPreferences): Double = units.displayValue(canonical, kind = kind)

    /** Every transform rises, so the two ends keep their order. */
    fun displayRange(range: ClosedFloatingPointRange<Double>, kind: MetricKind, units: UnitPreferences): ClosedFloatingPointRange<Double> =
        units.displayValue(range.start, kind = kind)..units.displayValue(range.endInclusive, kind = kind)

    fun entrySuffix(kind: MetricKind, units: UnitPreferences): String = MetricValueFormatter.unitSuffix(kind, units)
}

/** Whether what is typed can be a reading, judged in the unit it is stored in. */
internal object MeasureEntryValidation {
    fun validateScalar(raw: String, kind: MetricKind, units: UnitPreferences): MeasurementRanges.ValidationOutcome =
        validate(raw, MeasurementRanges.range(`for` = kind)) { MeasureEntryConversion.canonicalScalar(it, kind, units) }

    fun validateBloodPressure(raw: String, component: MeasurementRanges.BloodPressureComponent, units: UnitPreferences): MeasurementRanges.ValidationOutcome =
        validate(raw, range(component)) { units.canonicalBloodPressure(fromDisplayed = it) }

    private fun validate(raw: String, range: ClosedFloatingPointRange<Double>?, canonical: (Double) -> Double): MeasurementRanges.ValidationOutcome {
        val trimmed = raw.trimmingWhitespaces()
        if (trimmed.isEmpty()) return MeasurementRanges.ValidationOutcome.empty
        val value = canonical(LocaleDecimalParser.parse(trimmed) ?: return MeasurementRanges.ValidationOutcome.notANumber)
        return when {
            range == null -> MeasurementRanges.ValidationOutcome.ok
            value < range.start -> MeasurementRanges.ValidationOutcome.belowMinimum
            value > range.endInclusive -> MeasurementRanges.ValidationOutcome.aboveMaximum
            else -> MeasurementRanges.ValidationOutcome.ok
        }
    }

    private fun range(component: MeasurementRanges.BloodPressureComponent) = when (component) {
        MeasurementRanges.BloodPressureComponent.systolic -> MeasurementRanges.bloodPressureSystolic
        MeasurementRanges.BloodPressureComponent.diastolic -> MeasurementRanges.bloodPressureDiastolic
    }

    /** An upper value that is not above the lower one was typed the wrong way round. True until both can be read. */
    fun bloodPressureOrderIsValid(systolic: String, diastolic: String): Boolean {
        val sys = LocaleDecimalParser.parse(systolic.trimmingWhitespaces()) ?: return true
        val dia = LocaleDecimalParser.parse(diastolic.trimmingWhitespaces()) ?: return true
        return sys > dia
    }

    fun bloodPressureOrderError(systolic: String, diastolic: String): String? =
        if (bloodPressureOrderIsValid(systolic, diastolic)) null else localized("Systolic must be higher than diastolic. Please check the values.")

    data class BloodPressurePlaceholders(val systolic: String, val diastolic: String)

    /** 120/80 in the unit of the account. */
    fun bloodPressurePlaceholders(units: UnitPreferences): BloodPressurePlaceholders {
        val digits = if (units.bloodPressure == BloodPressureUnit.mmHg) 0..0 else 0..1
        fun text(mmHg: Double) = HLValueFormat.number(units.convertBloodPressure(mmHg), fractionDigits = digits, grouping = false)
        return BloodPressurePlaceholders(text(120.0), text(80.0))
    }

    /** What stands below the field, with the range in the unit that is typed. Null when there is nothing to say. */
    fun localizedError(
        `for`: MeasurementRanges.ValidationOutcome,
        kind: MetricKind,
        component: MeasurementRanges.BloodPressureComponent? = null,
        units: UnitPreferences,
    ): String? = when (`for`) {
        MeasurementRanges.ValidationOutcome.ok, MeasurementRanges.ValidationOutcome.empty -> null
        MeasurementRanges.ValidationOutcome.notANumber -> localized("Please enter a number.")
        MeasurementRanges.ValidationOutcome.belowMinimum, MeasurementRanges.ValidationOutcome.aboveMaximum ->
            (component?.let(::range) ?: MeasurementRanges.range(`for` = kind))?.let {
                val shown = MeasureEntryConversion.displayRange(it, kind, units)
                localized("Value outside the expected range (%@).", MeasurementRanges.formatRange(shown, unit = MeasureEntryConversion.entrySuffix(kind, units)))
            }
    }
}

// inlined: canonicalGlucose: canonicalValue, which every kind takes
