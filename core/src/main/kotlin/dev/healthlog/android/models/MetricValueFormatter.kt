package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.safeServerBPString
import dev.healthlog.android.util.safeServerIntString

/**
 * How many places a page shows of a value whose unit names none. iOS 1.7 shows
 * one of every kind here, though the tile shows the two of its descriptor: a
 * waist to height of 0.54 read "0.5" beside a limit of 0.5. The descriptor
 * lives in :designsystem; MetricPrecisionTests holds the two together.
 */
val MetricKind.detailFractionDigits: IntRange
    get() = when (this) {
        MetricKind.walkingSpeed, MetricKind.walkingStepLength, MetricKind.stairAscentSpeed, MetricKind.stairDescentSpeed,
        MetricKind.waistToHeight, MetricKind.stateOfMindValence, MetricKind.fev1, MetricKind.fvc,
        MetricKind.runningSpeed, MetricKind.runningStrideLength, MetricKind.rowingSpeed,
        -> 0..2
        else -> 0..1
    }

/** The one way a reading becomes text, so a tile, a list and a chart show the same number. */
object MetricValueFormatter {
    enum class GlucoseSourceState {
        /** mg/dL. */
        canonical,

        /** A point of a series: the server has converted it. */
        seriesPreConvertedGlucose,
    }

    fun unitSuffix(`for`: MetricKind, units: UnitPreferences): String = units.unitLabel(`for`)

    fun formatScalar(
        value: Double,
        kind: MetricKind,
        units: UnitPreferences,
        glucose: GlucoseSourceState = GlucoseSourceState.canonical,
    ): String = account(value, kind = kind, units = units, glucose = glucose) {
        HLNumberFormat.decimalMaximumFractionDigits(it, maximumFractionDigits = kind.detailFractionDigits.last)
    }

    /** The places of a change of [kind]: those of its value, and one at most where the unit of the account decides. */
    fun deltaFractionDigits(kind: MetricKind, units: UnitPreferences): IntRange =
        if (units.transform(kind).fractionDigits == null) kind.detailFractionDigits else 0..1

    /** Converts, then rounds to the places of the unit. Without fixed places [identity] writes the converted number. */
    fun account(
        value: Double,
        kind: MetricKind,
        units: UnitPreferences,
        glucose: GlucoseSourceState = GlucoseSourceState.canonical,
        identity: (Double) -> String,
    ): String {
        if (!value.isFinite()) return emDashPlaceholder
        val transform = units.transform(kind)
        val displayed = if (kind.unitFamily == UnitFamily.glucose && glucose == GlucoseSourceState.seriesPreConvertedGlucose) {
            value
        } else {
            transform.display(value)
        }
        if (!displayed.isFinite()) return emDashPlaceholder
        val digits = transform.fractionDigits ?: return identity(displayed)
        return if (digits == 0) displayed.safeServerIntString() else HLNumberFormat.decimal(displayed, digits)
    }

    /** "128/82", in kilopascals with one place. */
    fun formatBloodPressure(systolic: Double, diastolic: Double, units: UnitPreferences): String {
        val sysValue = units.convertBloodPressure(systolic)
        val diaValue = units.convertBloodPressure(diastolic)
        if (units.bloodPressure == BloodPressureUnit.mmHg) return safeServerBPString(systolic = sysValue, diastolic = diaValue)
        return "${HLNumberFormat.decimal(sysValue, 1)}/${HLNumberFormat.decimal(diaValue, 1)}"
    }

    fun formattedValue(
        measurement: Measurement,
        units: UnitPreferences,
        glucose: GlucoseSourceState = GlucoseSourceState.canonical,
    ): String = when (measurement.value) {
        is MeasurementValue.Scalar -> formatScalar(measurement.value.value, kind = measurement.kind, units = units, glucose = glucose)
        is MeasurementValue.BloodPressure ->
            formatBloodPressure(systolic = measurement.value.systolic, diastolic = measurement.value.diastolic, units = units)
    }
}
// inlined: styled: beside the descriptor, whose FormatStyle it takes, in MetricKindDescriptor+Sugar.kt
