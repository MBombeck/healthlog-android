package dev.healthlog.android.screens.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.util.rounded
import java.time.Instant
import kotlin.math.PI
import kotlin.math.sqrt

object HistoryLineChart {
    /** A dated value as it is drawn. */
    data class Point(val id: String, val date: Instant, val value: Double)

    fun ordered(points: List<Point>): List<Point> = points.sortedBy { it.date }
}

/** A few dated values on a line, each with its dot. The last one carries a word of its own. */
@Composable
fun HistoryLineChart(
    title: String,
    points: List<HistoryLineChart.Point>,
    /** The whole scale, or null for one that fits the values. */
    yDomain: ClosedFloatingPointRange<Double>?,
    xValueLabel: String,
    yValueLabel: String,
    annotation: (HistoryLineChart.Point) -> String?,
    accessibilityDescription: (HistoryLineChart.Point) -> String,
    modifier: Modifier = Modifier,
) {
    val ordered = HistoryLineChart.ordered(points)
    if (ordered.isEmpty()) return
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, ordered) { it.date } }
    val domain = yDomain ?: fittingDomain(ordered.map { it.value })
    val spoken = ordered.joinToString("; ", transform = accessibilityDescription)
    val last = ordered.last()
    val descriptor = HLChartAX.singleSeries(
        title = title,
        summary = spoken,
        xAxisTitle = xValueLabel,
        yAxisTitle = yValueLabel,
        seriesName = yValueLabel,
        points = ordered.mapIndexed { index, point -> HLChartAX.Point(index.toDouble(), point.value, HLDateFormat.date(point.date)) },
        yValueLabel = { HLValueFormat.number(it, fractionDigits = 0..1) },
    )
    HLCard(title, modifier) {
        HLChart(
            dates = ordered.first().date..last.date,
            domain = domain,
            ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
            unit = "",
            modifier = Modifier.accessibilityChartDescriptor(descriptor),
            overlay = { proxy ->
                Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it })) {
                    if (selected == null) {
                        annotation(last)?.let {
                            Text(it, Modifier.clearAndSetSemantics {}.above(proxy, last), Font.hlCaption2, HLText.secondary, lineLimit = 1)
                        }
                    } else {
                        with(HLChartScrubber) {
                            HLScrubCallout(
                                title = HLDateFormat.date(selected.date),
                                value = annotation(selected) ?: HLValueFormat.number(selected.value, fractionDigits = 0..1),
                                modifier = Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date),
                            )
                        }
                    }
                }
            },
        ) { proxy ->
            val places = ordered.map { Offset(proxy.x(it.date), proxy.y(it.value)) }
            val line = Path().apply { places.forEachIndexed { index, place -> if (index == 0) moveTo(place.x, place.y) else lineTo(place.x, place.y) } }
            drawPath(line, HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx(), join = StrokeJoin.Round))
            places.forEachIndexed { index, place -> drawCircle(HLChartTints.series, symbolRadius(if (index == places.lastIndex) 55f else 35f), place) }
            if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.value) }
        }
    }
}

/** `.symbolSize(_:)` counts the area in square points. */
internal fun DrawScope.symbolRadius(area: Float): Float = sqrt(area / PI.toFloat()).dp.toPx()

/** `.annotation(position: .top, alignment: .trailing)`: ends over the point, and stays inside the plot. */
private fun Modifier.above(proxy: HLChartProxy, point: HistoryLineChart.Point): Modifier = layout { measurable, constraints ->
    val text = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val left = (proxy.x(point.date) - text.width).toDouble().rounded().toInt().coerceIn(0, maxOf(0, constraints.maxWidth - text.width))
    val top = (proxy.y(point.value) - symbolGap.toPx() - text.height).toDouble().rounded().toInt().coerceAtLeast(-proxy.origin.y.toDouble().rounded().toInt())
    layout(constraints.maxWidth, text.height) { text.place(left, top) }
}

private val symbolGap = 6.dp

/** Room above and below, so that no dot lies on the edge. */
private fun fittingDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
    val low = values.min()
    val high = values.max()
    val room = maxOf((high - low) * 0.1, 0.5)
    return low - room..high + room
}

// inlined: orderedPoints, accessibilityValue, chartDescriptor, YDomainModifier: in the chart
