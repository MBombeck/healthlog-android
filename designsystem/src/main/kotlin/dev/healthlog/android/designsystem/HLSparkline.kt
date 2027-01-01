package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

object HLSparkline {
    enum class Mode { line, bar }

    /** The one tint of every sparkline: a step quieter than a detail chart's line, because it sits beside a number that carries the card. */
    val defaultTint: Color get() = HLChartTints.seriesMid

    /**
     * The value axis of a series: 5 % room above and below, at least
     * [minimumSpan] tall with the data in its middle, never below zero for a
     * series that is not.
     */
    fun yDomain(values: List<Double>, minimumSpan: Double? = null): ClosedFloatingPointRange<Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return 0.0..1.0
        val (lo, hi) = finite.min() to finite.max()
        val pad = (hi - lo) * 0.05
        val least = maxOf(minimumSpan ?: 0.0, if (hi + pad > lo - pad) 0.0 else 1.0)
        if (hi - lo + 2 * pad >= least) return (lo - pad)..(hi + pad)
        val lower = (lo + hi) / 2 - least / 2
        return if (lo >= 0 && lower < 0) 0.0..least else lower..(lower + least)
    }

    /** "7 values, rising from 70 to 71.2" */
    @Composable
    internal fun summary(values: List<Double>): String {
        if (values.isEmpty()) return localizedString("No data")
        val trend = localizedString(if (values.last() >= values.first()) "rising" else "falling")
        return localizedString("chart.sparkline.summary %lld %@ %@ %@", values.size, trend, format(values.first()), format(values.last()))
    }

    internal fun format(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..1)
}

/**
 * A small line without axes beside a number. [smoothing] draws the curve of the
 * metric charts, which never shows a peak that was not measured; [minimumSpan]
 * keeps a calm series calm. A single value or none draws a hairline. The
 * height is the caller's.
 */
@Composable
fun HLSparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    mode: HLSparkline.Mode = HLSparkline.Mode.line,
    tint: Color = HLSparkline.defaultTint,
    smoothing: Boolean = true,
    minimumSpan: Double? = null,
) {
    val label = localizedString("chart.series.sparkline")
    val summary = HLSparkline.summary(values)
    val hairline = HLText.tertiary
    // A series that changes glides from the old values to the new; one of another length has nothing to glide from.
    var from by remember { mutableStateOf(values) }
    var to by remember { mutableStateOf(values) }
    val progress = remember { Animatable(1f) }
    val spring = hlAnimation(HLMotion.spring<Float>())
    LaunchedEffect(values) {
        if (values == to) return@LaunchedEffect
        from = if (values.size == to.size) blend(from, to, progress.value) else values
        to = values
        progress.snapTo(0f)
        progress.animateTo(1f, spring)
    }
    val drawn = rememberDrawIn()
    Spacer(
        modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = summary
            }
            .drawBehind {
                if (to.size < 2) return@drawBehind drawLine(hairline, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                val shown = if (progress.value == 1f) to else blend(from, to, progress.value)
                val domain = HLSparkline.yDomain(shown, minimumSpan)
                fun y(value: Double) = (size.height * (1 - (value - domain.start) / (domain.endInclusive - domain.start))).toFloat()
                when (mode) {
                    HLSparkline.Mode.line -> drawnIn(drawn.value) { drawSeries(shown.mapIndexed { index, value -> Offset(size.width * index / (shown.size - 1), y(value)) }, tint, smoothing) }
                    HLSparkline.Mode.bar -> drawnIn(drawn.value) { drawBars(shown.map(::y), tint) }
                }
            },
    )
}

private fun blend(from: List<Double>, to: List<Double>, share: Float): List<Double> =
    if (from.size != to.size) to else from.zip(to) { old, new -> old + (new - old) * share }

private fun DrawScope.drawSeries(points: List<Offset>, tint: Color, smoothing: Boolean) {
    val path = if (smoothing) monotonePath(points) else Path().apply { points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) } }
    drawPath(path, tint, style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Bars stand on the lower edge, as those of Swift Charts on an axis that does not reach zero. */
private fun DrawScope.drawBars(tops: List<Float>, tint: Color) {
    val place = size.width / tops.size
    val width = place * 0.6f
    tops.forEachIndexed { index, top ->
        drawRoundRect(tint, Offset(place * index + (place - width) / 2, top), Size(width, size.height - top), CornerRadius(2.dp.toPx()))
    }
}

// omitted: interpolation: smoothing chooses the path where it is drawn
// omitted: accessibilitySummary, makeAXDescriptor: summary, which on iOS stands in the descriptor; there is no audio graph here
// omitted: emptyHairline, chartBody, chart, Indexed, indexed: drawn above
