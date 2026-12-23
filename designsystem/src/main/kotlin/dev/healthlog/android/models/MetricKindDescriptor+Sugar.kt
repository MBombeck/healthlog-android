package dev.healthlog.android.models

/** `MetricKind.weight.descriptor.sfSymbol` */
val MetricKind.descriptor: MetricKindDescriptor get() = MetricKindDescriptor.descriptor(this)

// omitted: formattedPrimary, unitSuffix: extensions of DashboardMetric, which comes with the start page
// UnitFamily and unitFamily are in :core, see MetricKind+UnitFamily.kt
