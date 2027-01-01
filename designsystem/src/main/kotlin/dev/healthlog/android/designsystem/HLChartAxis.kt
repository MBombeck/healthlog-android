package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The one value axis of every chart: labels at the leading edge, three ticks at the accessibility sizes, the unit above. */
internal object HLChartAxis {
    // omitted: valuePosition, unitPlacement, UnitPlacement, aboveAxis, alongAxis, automaticValues: HLChart draws the one form there is

    /** Gap between the unit and the plot. */
    val unitGap: Dp = HLSpace.md

    /** Ticks a chart asks for at the accessibility sizes. */
    const val accessibilityTickCount = 3

    /**
     * A tick is a round number, so it is written out: 36.25 and not 36.2. iOS
     * 1.7 stops at one place and puts the same number at several lines.
     */
    val tickFractionDigits = 0..4

    // omitted: values, dates: HLChart draws both axes

    /** The words under a tick of the axis over the hours of a day ("06:00", "6:00 AM"). Its ticks are those of the dates, counted in the same zone. */
    fun hours(date: Instant, zone: ZoneId?): String = HLChartDateAxis.clockLabel(date, zone)

    fun valueLabel(number: Double?, label: ((Double) -> String)?): String = when {
        number == null -> ""
        label != null -> label(number)
        else -> HLValueFormat.number(number, fractionDigits = tickFractionDigits)
    }
}

/** From the plot to the label of a value; Swift Charts leaves as much before the widest label. */
private val tickLength: Dp = 4.dp

/**
 * A date stands behind its line and below the plot. The Swift code asks for
 * `anchor: .top`, which reads as centred; Swift Charts draws it like this all
 * the same, measured on the picture of the iPhone and in a small program.
 */
private val dateLabelGap: Dp = 4.dp

/** The dashes of a grid line Swift Charts draws on its own terms, measured on its picture. */
private val gridDash: Dp = 3.dp

/** The unit at the top of the value axis. */
@Composable
internal fun HLChartUnitLabel(unit: String, modifier: Modifier = Modifier) = Text(unit, modifier, Font.hlCaption.weight(Font.Weight.semibold), HLText.secondary)

/** Turns a date and a value into a place in the plot, in pixels. */
class HLChartProxy internal constructor(
    val size: Size,
    private val first: Instant,
    private val last: Instant,
    private val low: Double,
    private val high: Double,
    /** Where the plot begins inside the chart. What floats over the plot may use the room of the labels up to the chart's edge. */
    val origin: Offset = Offset.Zero,
) {
    fun x(date: Instant): Float {
        val span = last.timeIntervalSince(first)
        return if (span <= 0) size.width / 2 else (date.timeIntervalSince(first) / span * size.width).toFloat()
    }

    fun y(value: Double): Float = if (high <= low) size.height / 2 else (size.height * (1 - (value - low) / (high - low))).toFloat()

    /** `proxy.value(atX:)` */
    fun date(atX: Float): Instant = first.plusMillis((last.timeIntervalSince(first) * 1000 * (atX / size.width).coerceIn(0f, 1f)).toLong())
}

/**
 * The frame every chart shares (`.hlChartAxes`, `.hlChartUnit`): the unit, the
 * value labels with their lines, the dates with theirs, and the plot between
 * them, where [plot] draws the series. Swift Charts has no counterpart, so the
 * marks are drawn on one canvas; the labels are texts and appear in the tree.
 */
@Composable
fun HLChart(
    dates: ClosedRange<Instant>,
    domain: ClosedFloatingPointRange<Double>,
    ticks: List<Double>,
    unit: String,
    modifier: Modifier = Modifier,
    height: Dp = HLChartStyle.heightRegular,
    label: ((Double) -> String)? = null,
    timeZone: ZoneId? = null,
    /** The axis over the hours of a day or a night ([HLChartAxis.hours]): the time of day in the reader's own form. */
    showsHours: Boolean = false,
    /** False for lanes: their labels name a height, and nothing is to be read off a line there. */
    showsValueLines: Boolean = true,
    /** What the plot shows while it glides to [dates] and [domain]. The labels are those of the end. */
    shownDates: ClosedRange<Instant> = dates,
    shownDomain: ClosedFloatingPointRange<Double> = domain,
    /** `proxy.plotFrame`: where the plot begins and how wide it is, for what stands under it. */
    onPlotSpan: (leading: Dp, width: Dp) -> Unit = { _, _ -> },
    /** Drawn on the grid, below everything else. */
    behind: (DrawScope.(HLChartProxy) -> Unit)? = null,
    /** Texts below the marks: Swift Charts draws an annotation in the layer of its mark, and the series runs over it. */
    underlay: (@Composable BoxScope.(HLChartProxy) -> Unit)? = null,
    overlay: (@Composable (HLChartProxy) -> Unit)? = null,
    plot: DrawScope.(HLChartProxy) -> Unit,
) {
    val typeSize = LocalDynamicTypeSize.current
    val locale = DeviceLocale.clock(LocalConfiguration.current.locales[0])
    val calendar = HLChartDateAxis.zoned(timeZone)
    val dateTicks = HLChartDateAxis.ticks(dates.start, dates.endInclusive, calendar)
    val format = HLChartDateAxis.step(dates.endInclusive.timeIntervalSince(dates.start)).format
    val grid = HLChartTints.series.opacity(HLChartGrid.lineOpacity)
    val tick = HLText.tertiary
    val drawn = rememberDrawIn()
    var plotSize by remember { mutableStateOf<Size?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    fun proxy(size: Size) = HLChartProxy(size, shownDates.start, shownDates.endInclusive, shownDomain.start, shownDomain.endInclusive, origin)

    Layout(
        content = {
            Box { if (unit.isNotEmpty()) HLChartUnitLabel(unit) }
            Box(
                Modifier.drawBehind {
                    val proxy = proxy(size)
                    val line = HLChartGrid.lineWidth.toPx()
                    if (showsValueLines) for (value in ticks) {
                        val y = proxy.y(value)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), line)
                        drawLine(tick, Offset(-tickLength.toPx(), y), Offset(0f, y), line)
                    }
                    // A line Swift Charts draws on its own terms is dashed.
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(gridDash.toPx(), gridDash.toPx()))
                    for (date in dateTicks) {
                        val x = proxy.x(date)
                        drawLine(grid, Offset(x, 0f), Offset(x, size.height), line, pathEffect = dashes)
                    }
                    behind?.invoke(this, proxy)
                },
            ) {
                plotSize?.let { underlay?.invoke(this, proxy(it)) }
                Spacer(Modifier.fillMaxSize().drawBehind { drawnIn(drawn.value) { plot(proxy(size)) } })
                plotSize?.let { overlay?.invoke(proxy(it)) }
            }
            for (value in ticks) Text(HLChartAxis.valueLabel(value, label), HLTextRole.chartAxis)
            dateTicks.forEachIndexed { index, date ->
                Box { if (HLChartDateAxis.showsLabel(index, typeSize)) Text(if (showsHours) HLChartAxis.hours(date, timeZone) else LocaleFormats.current.date(date, format, locale, calendar.timeZone), HLTextRole.chartAxis) }
            }
        },
        modifier = modifier.fillMaxWidth().height(height),
    ) { parts, constraints ->
        val loose = Constraints()
        val unitLabel = parts[0].measure(loose)
        val values = parts.subList(2, 2 + ticks.size).map { it.measure(loose) }
        val days = parts.subList(2 + ticks.size, parts.size).map { it.measure(loose) }
        val gap = tickLength.roundToPx()
        val left = gap + (values.maxOfOrNull { it.width } ?: 0) + gap
        val top = if (unitLabel.height > 0) unitLabel.height + HLChartAxis.unitGap.roundToPx() else 0
        val below = (days.maxOfOrNull { it.height } ?: 0) + dateLabelGap.roundToPx()
        val width = max(0, constraints.maxWidth - left)
        val plotHeight = max(0, constraints.maxHeight - top - below)
        val placed = proxy(Size(width.toFloat(), plotHeight.toFloat()))
        if (plotSize != placed.size) {
            plotSize = placed.size
            origin = Offset(left.toFloat(), top.toFloat())
            onPlotSpan(left.toDp(), width.toDp())
        }
        val area = parts[1].measure(Constraints.fixed(width, plotHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            unitLabel.place(0, 0)
            area.place(left, top)
            values.forEachIndexed { index, text -> text.place(left - gap - text.width, (top + placed.y(ticks[index]) - text.height / 2).toInt()) }
            days.forEachIndexed { index, text ->
                val start = (left + placed.x(dateTicks[index])).roundToInt() + dateLabelGap.roundToPx()
                text.place(start.coerceAtMost(max(0, constraints.maxWidth - text.width)), top + plotHeight + dateLabelGap.roundToPx())
            }
        }
    }
}

/** The ticks a chart asks for: every [step], or where it names none as many as the system would choose. */
fun chartTicks(domain: ClosedFloatingPointRange<Double>, step: Double?, typeSize: DynamicTypeSize, desiredCount: Int = automaticTickCount): List<Double> =
    if (step != null) {
        multiples(domain, step)
    } else {
        automaticTicks(domain, desiredCount = if (typeSize.isAccessibilitySize) HLChartAxis.accessibilityTickCount else desiredCount)
    }

/**
 * `AxisMarkValues.automatic(desiredCount:)`. Apple does not say how it chooses;
 * this rule gives the same ticks as the running framework on every domain of
 * `port/vectors/values/chart-ticks.json`: of the steps 1, 2, 2.5 and 5 times a
 * power of ten the one whose number of ticks comes closest, the finer of two. A
 * step of 2.5 or 0.25, which makes the labels longer, loses against its equal.
 */
internal fun automaticTicks(domain: ClosedFloatingPointRange<Double>, desiredCount: Int): List<Double> {
    val span = domain.endInclusive - domain.start
    if (span <= 0 || !span.isFinite()) return emptyList()
    val step = niceSteps(span).minBy { 2 * abs(multiples(domain, it.size).size - desiredCount) + it.penalty }
    return multiples(domain, step.size)
}

/** What `.automatic` without a number aims at. */
internal const val automaticTickCount = 4

/** From fine to coarse. */
private fun niceSteps(span: Double): List<NiceStep> {
    val power = floor(log10(span)).toInt()
    return (power - 2..power).flatMap { exponent ->
        listOf(1.0, 2.0, 2.5, 5.0).map { NiceStep(size = it * 10.0.pow(exponent), penalty = if (it == 2.5 && exponent < 1) 1 else 0) }
    }
}

private class NiceStep(val size: Double, val penalty: Int)

private fun multiples(domain: ClosedFloatingPointRange<Double>, step: Double): List<Double> {
    val first = ceil(domain.start / step - 1e-9).toLong()
    val last = floor(domain.endInclusive / step + 1e-9).toLong()
    return (first..last).map { it * step }
}

/** The domain Swift Charts gives numbers it is told nothing about: from zero, up to the next tick. */
fun automaticDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
    val high = values.filter { it.isFinite() }.maxOrNull()?.takeIf { it > 0 } ?: return 0.0..1.0
    val step = niceSteps(high).minBy { 2 * abs(ceil(high / it.size - 1e-9).toInt() + 1 - automaticTickCount) + it.penalty }.size
    return 0.0..ceil(high / step - 1e-9) * step
}

/** From the plot to the label of a number under it. */
private val numberLabelGap: Dp = 4.dp

/** From the numbers under the plot to the title of their axis. */
private val axisTitleGap: Dp = 8.dp

/**
 * A cloud of points with a number on either axis (`Chart { PointMark }` with
 * `.hlChartValueAxis()`, `.chartXAxisLabel(_:)` and `.hlChartUnit(_:)`). Nobody
 * names a domain, so both axes begin at zero, as Swift Charts does it. The
 * horizontal axis keeps the system's own look: darker dashes that reach down
 * beside the numbers.
 */
@Composable
fun HLScatterChart(
    points: List<Pair<Double, Double>>,
    xAxisTitle: String,
    unit: String,
    modifier: Modifier = Modifier,
    height: Dp = HLChartStyle.heightRegular,
    symbolSize: Float = HLChartStyle.scatterSymbolSize,
    foregroundStyle: Color = HLText.secondary,
) {
    val typeSize = LocalDynamicTypeSize.current
    val across = automaticDomain(points.map { it.first })
    val up = automaticDomain(points.map { it.second })
    val columns = automaticTicks(across, desiredCount = 4)
    val rows = chartTicks(up, null, typeSize)
    val grid = HLChartTints.series.opacity(HLChartGrid.lineOpacity)
    val tick = HLText.tertiary
    val dashed = SystemColor.separator
    val quiet = SystemColor.secondaryLabel
    Layout(
        content = {
            Box { HLChartUnitLabel(unit) }
            Box(
                Modifier.drawBehind {
                    fun x(value: Double) = ((value - across.start) / (across.endInclusive - across.start) * size.width).toFloat()
                    fun y(value: Double) = (size.height * (1 - (value - up.start) / (up.endInclusive - up.start))).toFloat()
                    val line = HLChartGrid.lineWidth.toPx()
                    for (value in rows) {
                        drawLine(grid, Offset(0f, y(value)), Offset(size.width, y(value)), line)
                        drawLine(tick, Offset(-tickLength.toPx(), y(value)), Offset(0f, y(value)), line)
                    }
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(gridDash.toPx(), gridDash.toPx()))
                    val below = size.height + (numberLabelGap * 2 + 10.dp).toPx()
                    for (value in columns) drawLine(dashed, Offset(x(value), 0f), Offset(x(value), below), line, pathEffect = dashes)
                    val radius = sqrt(symbolSize / PI).toFloat().dp.toPx()
                    for ((first, second) in points) drawCircle(foregroundStyle, radius, Offset(x(first), y(second)))
                },
            )
            Text(xAxisTitle, font = Font.hlCaption2, foregroundStyle = quiet)
            for (value in rows) Text(HLChartAxis.valueLabel(value, null), HLTextRole.chartAxis)
            for (value in columns) Text(HLChartAxis.valueLabel(value, null), font = Font.hlCaption2, foregroundStyle = quiet)
        },
        modifier = modifier.fillMaxWidth().height(height),
    ) { parts, constraints ->
        val loose = Constraints()
        val unitLabel = parts[0].measure(loose)
        val title = parts[2].measure(loose)
        val values = parts.subList(3, 3 + rows.size).map { it.measure(loose) }
        val numbers = parts.subList(3 + rows.size, parts.size).map { it.measure(loose) }
        val gap = tickLength.roundToPx()
        val left = gap + (values.maxOfOrNull { it.width } ?: 0) + gap
        val top = unitLabel.height + HLChartAxis.unitGap.roundToPx()
        val numberTop = numberLabelGap.roundToPx()
        val below = numberTop + (numbers.maxOfOrNull { it.height } ?: 0) + axisTitleGap.roundToPx() + title.height
        val width = max(0, constraints.maxWidth - left)
        val plotHeight = max(0, constraints.maxHeight - top - below)
        val area = parts[1].measure(Constraints.fixed(width, plotHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            unitLabel.place(0, 0)
            area.place(left, top)
            values.forEachIndexed { index, text ->
                val y = top + plotHeight * (1 - (rows[index] - up.start) / (up.endInclusive - up.start))
                text.place(left - gap - text.width, (y - text.height / 2).toInt())
            }
            numbers.forEachIndexed { index, text ->
                val x = left + ((columns[index] - across.start) / (across.endInclusive - across.start) * width).roundToInt() + numberLabelGap.roundToPx()
                // Without the room for it a number is left out, not cut.
                if (x + text.width <= constraints.maxWidth) text.place(x, top + plotHeight + numberTop)
            }
            title.place(left, constraints.maxHeight - title.height)
        }
    }
}

// omitted: hlChartAxes, hlChartValueAxis: HLChart and HLScatterChart draw both axes and the unit
// inlined: hlChartUnit: HLChart and HLScatterChart draw both axes and the unit
