package dev.healthlog.android.models

/** `MetricKind.weight.descriptor.sfSymbol` */
val MetricKind.descriptor: MetricKindDescriptor get() = MetricKindDescriptor.descriptor(this)

/** The name of the metric. Swift: `Measurement.swift`, which has no colours to know here. */
val MetricKind.displayName: String get() = descriptor.title

// omitted: formattedPrimary, unitSuffix: extensions of DashboardMetric, which comes with the start page
// UnitFamily and unitFamily are in :core, see MetricKind+UnitFamily.kt
