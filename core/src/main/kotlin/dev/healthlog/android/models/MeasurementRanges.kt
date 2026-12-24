package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

/** What can be entered by hand. Wide on purpose: it catches a slip of the finger and judges nobody. */
object MeasurementRanges {
    enum class ValidationOutcome {
        /** Nothing is said, and nothing can be saved. */
        empty,
        ok,
        belowMinimum,
        aboveMaximum,
        notANumber,
    }

    /** Null for a kind that is not entered by hand. */
    fun range(`for`: MetricKind): ClosedFloatingPointRange<Double>? = when (`for`) {
        MetricKind.weight -> 0.1..600.0
        MetricKind.bodyFat -> 1.0..70.0
        MetricKind.pulse, MetricKind.restingHeartRate -> 30.0..250.0
        MetricKind.bodyTemperature -> 30.0..45.0
        MetricKind.spo2 -> 50.0..100.0
        MetricKind.glucose -> 20.0..800.0
        MetricKind.bodyWater -> 1.0..100.0
        MetricKind.boneMass -> 0.5..10.0
        MetricKind.hrv -> 1.0..500.0
        MetricKind.vo2Max -> 10.0..90.0
        MetricKind.respiratoryRate -> respiratoryRate
        MetricKind.painNRS -> 0.0..10.0
        MetricKind.gripStrength -> 0.0..120.0
        MetricKind.waistCircumference -> 30.0..250.0
        else -> null
    }

    val bloodPressureSystolic: ClosedFloatingPointRange<Double> = 50.0..260.0
    val bloodPressureDiastolic: ClosedFloatingPointRange<Double> = 30.0..180.0
    val respiratoryRate: ClosedFloatingPointRange<Double> = 4.0..60.0

    fun validate(value: String, `for`: MetricKind): ValidationOutcome = validate(value, range(`for` = `for`))

    /** Each half by itself, with its own message below its field. */
    fun validateBloodPressure(value: String, component: BloodPressureComponent): ValidationOutcome = validate(value, range(component))

    private fun validate(value: String, range: ClosedFloatingPointRange<Double>?): ValidationOutcome {
        val trimmed = value.trimmingWhitespaces()
        if (trimmed.isEmpty()) return ValidationOutcome.empty
        val number = LocaleDecimalParser.parse(trimmed) ?: return ValidationOutcome.notANumber
        return when {
            range == null -> ValidationOutcome.ok
            number < range.start -> ValidationOutcome.belowMinimum
            number > range.endInclusive -> ValidationOutcome.aboveMaximum
            else -> ValidationOutcome.ok
        }
    }

    /** "0,1 bis 600 kg" */
    fun formatRange(range: ClosedFloatingPointRange<Double>, unit: String): String {
        fun written(value: Double) = LocaleFormats.current.number(value, 0, 2, Locale.getDefault())
        val text = HLNumberFormat.range(written(range.start), written(range.endInclusive))
        return if (unit.isEmpty()) text else "$text $unit"
    }

    /** What stands below the field. Null when there is nothing to say. */
    fun localizedError(`for`: ValidationOutcome, kind: MetricKind, component: BloodPressureComponent? = null): String? = when (`for`) {
        ValidationOutcome.ok, ValidationOutcome.empty -> null
        ValidationOutcome.notANumber -> localized("Please enter a number.")
        ValidationOutcome.belowMinimum, ValidationOutcome.aboveMaximum ->
            (if (component != null) range(component) else range(`for` = kind))
                ?.let { localized("Value outside the expected range (%@).", formatRange(it, unit = kind.unit)) }
    }

    enum class BloodPressureComponent { systolic, diastolic }

    private fun range(component: BloodPressureComponent) = when (component) {
        BloodPressureComponent.systolic -> bloodPressureSystolic
        BloodPressureComponent.diastolic -> bloodPressureDiastolic
    }
}
