package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/** The one value axis of every chart: labels at the leading edge, three ticks at the accessibility sizes, the unit above. */
internal object HLChartAxis {
    // omitted: valuePosition, unitPlacement, UnitPlacement, aboveAxis, alongAxis, automaticValues: HLChart draws the one form there is

    /** Gap between the unit and the plot. */
    val unitGap: Dp = HLSpace.md

    /** Ticks a chart asks for at the accessibility sizes. */
    const val accessibilityTickCount = 3

    // omitted: values, dates: HLChart draws both axes

    fun valueLabel(number: Double?, label: ((Double) -> String)?): String = when {
        number == null -> ""
        label != null -> label(number)
        else -> HLValueFormat.number(number, fractionDigits = 0..1)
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
    overlay: (@Composable (HLChartProxy) -> Unit)? = null,
    plot: DrawScope.(HLChartProxy) -> Unit,
) {
    val typeSize = LocalDynamicTypeSize.current
    val locale = LocalConfiguration.current.locales[0]
    val calendar = HLChartDateAxis.zoned(timeZone)
    val dateTicks = HLChartDateAxis.ticks(dates.start, dates.endInclusive, calendar)
    val format = HLChartDateAxis.step(dates.endInclusive.timeIntervalSince(dates.start)).format
    val grid = HLChartTints.series.opacity(HLChartGrid.lineOpacity)
    val tick = HLText.tertiary
    var plotSize by remember { mutableStateOf<Size?>(null) }
    fun proxy(size: Size) = HLChartProxy(size, dates.start, dates.endInclusive, domain.start, domain.endInclusive)

    Layout(
        content = {
            Box { if (unit.isNotEmpty()) HLChartUnitLabel(unit) }
            Box(
                Modifier.drawBehind {
                    val proxy = proxy(size)
                    val line = HLChartGrid.lineWidth.toPx()
                    for (value in ticks) {
                        val y = proxy.y(value)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), line)
                        drawLine(tick, Offset(-tickLength.toPx(), y), Offset(0f, y), line)
                    }
                    // A line Swift Charts draws on its own terms is dashed.
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
                    for (date in dateTicks) {
                        val x = proxy.x(date)
                        drawLine(grid, Offset(x, 0f), Offset(x, size.height), line, pathEffect = dashes)
                    }
                    plot(proxy)
                },
            ) { plotSize?.let { overlay?.invoke(proxy(it)) } }
            for (value in ticks) Text(HLChartAxis.valueLabel(value, label), HLTextRole.chartAxis)
            dateTicks.forEachIndexed { index, date ->
                Box { if (HLChartDateAxis.showsLabel(index, typeSize)) Text(LocaleFormats.current.date(date, format, locale, calendar.timeZone), HLTextRole.chartAxis) }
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
        if (plotSize != placed.size) plotSize = placed.size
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

// omitted: hlChartAxes, hlChartValueAxis, hlChartUnit: HLChart draws both axes and the unit
