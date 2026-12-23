package dev.healthlog.android.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.rounded

/**
 * Builders for the spoken form of a chart. iOS hands the descriptor to
 * VoiceOver, which plays it as an audio graph. TalkBack has nothing like it, so
 * [accessibilityChartDescriptor] speaks title and summary; the axes and points
 * stay in the descriptor, where the tests read them.
 */
object HLChartAX {
    data class Point(val x: Double, val y: Double, val xLabel: String)

    data class Series(val name: String, val points: List<Pair<Double, Double>>, val continuous: Boolean)

    /** A line or point chart with one series. [title], [summary] and the axis titles are localized. */
    fun singleSeries(
        title: String,
        summary: String,
        xAxisTitle: String,
        yAxisTitle: String,
        seriesName: String,
        points: List<Point>,
        yValueLabel: (Double) -> String = { it.toLong().toString() },
    ): AXChartDescriptor {
        val xLabels = points.map { it.xLabel }
        return AXChartDescriptor(
            title = title,
            summary = summary,
            xAxis = AXNumericDataAxisDescriptor(xAxisTitle, range(points.map { it.x })) { value ->
                if (value.isFinite()) xLabels.getOrNull(value.rounded().toInt()).orEmpty() else ""
            },
            yAxis = AXNumericDataAxisDescriptor(yAxisTitle, range(points.map { it.y })) { if (it.isFinite()) yValueLabel(it) else "" },
            series = listOf(AXDataSeriesDescriptor(seriesName, isContinuous = true, dataPoints = points.map { AXDataPoint(it.x, it.y) })),
        )
    }

    /** Several series on the same axes, each to be read on its own. */
    fun multiSeries(
        title: String,
        summary: String,
        xAxisTitle: String,
        yAxisTitle: String,
        xRange: ClosedFloatingPointRange<Double>,
        yRange: ClosedFloatingPointRange<Double>,
        series: List<Series>,
        xValueLabel: (Double) -> String = { HLNumberFormat.decimal(it, fractionDigits = 1) },
        yValueLabel: (Double) -> String = { HLNumberFormat.decimal(it, fractionDigits = 1) },
    ): AXChartDescriptor = AXChartDescriptor(
        title = title,
        summary = summary,
        xAxis = AXNumericDataAxisDescriptor(xAxisTitle, widened(xRange.start, xRange.endInclusive)) { if (it.isFinite()) xValueLabel(it) else "" },
        yAxis = AXNumericDataAxisDescriptor(yAxisTitle, widened(yRange.start, yRange.endInclusive)) { if (it.isFinite()) yValueLabel(it) else "" },
        series = series.map { line -> AXDataSeriesDescriptor(line.name, line.continuous, line.points.map { (x, y) -> AXDataPoint(x, y) }) },
    )

    private fun range(values: List<Double>) = widened(values.minOrNull() ?: 0.0, values.maxOrNull() ?: 1.0)

    /** No range without a length: a single point or equal values get one unit more. */
    private fun widened(lower: Double, upper: Double) = lower..(if (upper > lower) upper else lower + 1)
}

data class AXDataPoint(val x: Double, val y: Double)

data class AXDataSeriesDescriptor(val name: String, val isContinuous: Boolean, val dataPoints: List<AXDataPoint>)

class AXNumericDataAxisDescriptor(
    val title: String,
    val range: ClosedFloatingPointRange<Double>,
    val valueDescriptionProvider: (Double) -> String,
)

class AXChartDescriptor(
    val title: String,
    val summary: String,
    val xAxis: AXNumericDataAxisDescriptor,
    val yAxis: AXNumericDataAxisDescriptor,
    val series: List<AXDataSeriesDescriptor>,
)
// omitted: HLChartDescriptor, makeChartDescriptor, updateChartDescriptor: a wrapper UIKit asks for; the modifier takes the descriptor itself
// omitted: descriptor: the property of that wrapper

/** `.accessibilityChartDescriptor(_:)`. A label or value the caller sets before it wins. */
fun Modifier.accessibilityChartDescriptor(descriptor: AXChartDescriptor): Modifier = semantics {
    contentDescription = descriptor.title
    stateDescription = descriptor.summary
}
