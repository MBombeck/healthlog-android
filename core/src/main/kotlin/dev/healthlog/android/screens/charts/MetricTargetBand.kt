package dev.healthlog.android.screens.charts

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesReferenceLine

/** The target of a chart as a pale band. From `MetricChartReferenceLines.swift`; its colour is in the charts module. */
data class MetricTargetBand(val lower: Double, val upper: Double, val appliesTo: SeriesReferenceLine.AppliesTo) {
    val id: String
        get() = appliesTo.rawValue

    companion object {
        /** One per series that has both edges, the lower below the upper. */
        fun bands(from: List<SeriesReferenceLine>): List<MetricTargetBand> =
            listOf(SeriesReferenceLine.AppliesTo.value, SeriesReferenceLine.AppliesTo.secondary).mapNotNull { series ->
                val own = from.filter { it.appliesTo == series && it.value.isFinite() }
                val lower = own.firstOrNull { it.kind == SeriesReferenceLine.Kind.lower }?.value ?: return@mapNotNull null
                val upper = own.firstOrNull { it.kind == SeriesReferenceLine.Kind.upper }?.value ?: return@mapNotNull null
                if (lower < upper) MetricTargetBand(lower = lower, upper = upper, appliesTo = series) else null
            }
    }
}

/** Single measurements are points: a curve would invent values between them. */
val MetricKind.showsMeasuredPoints: Boolean
    get() = this == MetricKind.bloodPressure || this == MetricKind.glucose
