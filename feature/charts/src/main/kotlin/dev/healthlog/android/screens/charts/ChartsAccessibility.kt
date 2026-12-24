package dev.healthlog.android.screens.charts

import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.AXDataPoint
import dev.healthlog.android.designsystem.AXDataSeriesDescriptor
import dev.healthlog.android.designsystem.AXNumericDataAxisDescriptor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.detailFractionDigits
import dev.healthlog.android.models.displayName
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** What is spoken of a metric chart: two series for the blood pressure, one for everything else. */
object ChartsAccessibility {
    /** [unit] is the one the points are in. Null: the series' own. */
    fun makeDescriptor(series: MeasurementSeries, kind: MetricKind, unit: String? = null, fractionDigits: IntRange = kind.detailFractionDigits): AXChartDescriptor {
        val shown = unit ?: series.resolvedUnit(kind)
        return AXChartDescriptor(
            title = localized("%@ trend", kind.displayName),
            summary = chartSummary(series.stats, unit = shown, fractionDigits),
            xAxis = makeXAxis(series.points),
            yAxis = AXNumericDataAxisDescriptor(shown, yRange(series)) { spoken(it, fractionDigits) },
            series = makeSeries(series, kind),
        )
    }

    // MARK: - Axes

    private fun makeXAxis(points: List<SeriesPoint>) =
        AXNumericDataAxisDescriptor(localized("Time"), 0.0..maxOf(points.size.toDouble(), 1.0)) { value ->
            points.getOrNull(value.rounded().toInt())?.let { HLDateFormat.dayMonth(it.at) }.orEmpty()
        }

    /** Up to one place, or the two of the metric: 3.9 mmol/L is not 3. */
    fun spoken(value: Double, fractionDigits: IntRange = 0..1): String = HLValueFormat.number(value, fractionDigits = fractionDigits)

    /** Over every drawn value, the diastolic ones too. */
    fun yRange(series: MeasurementSeries): ClosedFloatingPointRange<Double> {
        val values = series.points.flatMap { listOfNotNull(it.value, it.secondary) }.filter { it.isFinite() }
        val lower = values.minOrNull() ?: series.stats.min
        val highest = values.maxOrNull() ?: series.stats.max
        return lower..(if (highest > lower) highest else lower + 1)
    }

    // MARK: - Series

    private fun makeSeries(series: MeasurementSeries, kind: MetricKind): List<AXDataSeriesDescriptor> {
        val points = series.points
        fun line(name: String, value: (SeriesPoint) -> Double?) = AXDataSeriesDescriptor(
            name, isContinuous = true, dataPoints = points.mapIndexedNotNull { index, point -> value(point)?.let { AXDataPoint(index.toDouble(), it) } },
        )
        if (kind == MetricKind.bloodPressure && points.any { it.secondary != null }) {
            return listOf(line(localized("Systolic")) { it.value }, line(localized("Diastolic")) { it.secondary })
        }
        return listOf(line(kind.displayName) { it.value })
    }

    // MARK: - Summary

    fun chartSummary(stats: SeriesStats, unit: String, fractionDigits: IntRange = 0..1): String {
        fun spoken(value: Double) = spoken(value, fractionDigits)
        return localized("chart.a11y.summary", spoken(stats.mean), unit, spoken(stats.min), spoken(stats.max))
    }

    // omitted: makeYAxis: one line each, above
    // inlined: chartTitle: one line each, above
    // omitted: selectedPointAnnouncement: no view of iOS 1.7.0 calls it, the scrub speaks HLScrubCallout.spokenText
}
