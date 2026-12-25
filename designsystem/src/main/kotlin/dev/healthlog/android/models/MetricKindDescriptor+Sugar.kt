package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.safeServerBPString
import dev.healthlog.android.util.safeServerGroupedIntString
import dev.healthlog.android.util.safeServerIntString
import dev.healthlog.android.util.safeServerSleepDurationHM

/** `MetricKind.weight.descriptor.sfSymbol` */
val MetricKind.descriptor: MetricKindDescriptor get() = MetricKindDescriptor.descriptor(this)

/** The name of the metric. Swift: `Measurement.swift`, which has no colours to know here. */
val MetricKind.displayName: String get() = descriptor.title

/** From `MetricValueFormatter.swift`: a number that already stands in its display unit, in the form its descriptor names. */
fun MetricValueFormatter.styled(value: Double, style: MetricKindDescriptor.FormatStyle): String {
    if (!value.isFinite()) return emDashPlaceholder
    return when (style) {
        MetricKindDescriptor.FormatStyle.integer, MetricKindDescriptor.FormatStyle.bloodPressureCompound -> value.safeServerIntString()
        MetricKindDescriptor.FormatStyle.decimal1 -> HLNumberFormat.decimal(value, fractionDigits = 1)
        MetricKindDescriptor.FormatStyle.decimal2 -> HLNumberFormat.decimalMaximumFractionDigits(value, 2)
        MetricKindDescriptor.FormatStyle.durationHM -> value.safeServerSleepDurationHM
        MetricKindDescriptor.FormatStyle.groupedInteger -> value.safeServerGroupedIntString
        MetricKindDescriptor.FormatStyle.signedDecimal1 -> MetricKindDescriptor.formatSignedDecimal1(value)
    }
}

/** The value of a tile in the form of its descriptor, the dash without one. */
fun DashboardMetric.formattedPrimary(): String {
    val latest = latestValue?.takeIf { it.isFinite() } ?: return emDashPlaceholder
    val secondary = secondaryValue
    if (kind.descriptor.formatStyle == MetricKindDescriptor.FormatStyle.bloodPressureCompound && secondary != null) {
        return safeServerBPString(systolic = latest, diastolic = secondary)
    }
    return MetricValueFormatter.styled(latest, kind.descriptor.formatStyle)
}

/** The same in the unit of the account. Whatever has none keeps the form of its descriptor. */
fun DashboardMetric.formattedPrimary(units: UnitPreferences): String {
    val latest = latestValue?.takeIf { it.isFinite() } ?: return emDashPlaceholder
    return when (kind.unitFamily) {
        UnitFamily.bloodPressure -> {
            val secondary = secondaryValue?.takeIf { it.isFinite() }
            if (secondary != null) return MetricValueFormatter.formatBloodPressure(systolic = latest, diastolic = secondary, units = units)
            val sys = units.convertBloodPressure(latest)
            if (units.bloodPressure == BloodPressureUnit.mmHg) sys.safeServerIntString() else HLNumberFormat.decimal(sys, fractionDigits = 1)
        }
        null -> formattedPrimary()
        else -> MetricValueFormatter.account(latest, kind = kind, units = units) { MetricValueFormatter.styled(it, kind.descriptor.formatStyle) }
    }
}

/** The unit of the account for what is converted, else the one of the descriptor. */
fun DashboardMetric.unitSuffix(units: UnitPreferences): String = units.transform(kind).suffix ?: kind.descriptor.unitLabel

// omitted: descriptor: `metric.kind.descriptor`
// UnitFamily and unitFamily are in :core, see MetricKind+UnitFamily.kt
// inlined: detailFractionDigits: MetricValueFormatter.kt
