package dev.healthlog.android.screens.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.rememberTextWidth

// MARK: - Grid and axis

/** The lines behind every row at the step of the axis, the stretch after today a shade apart, and the line of today. Drawn once for the whole board. */
@Composable
fun TimelineGrid(window: TimelineWindow, today: Int, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxSize().clearAndSetSemantics {}) {
    fun x(day: Int): Float = window.fraction(day.toDouble()).toFloat() * size.width
    val step = TimelineAxisStep.step(window = window, width = size.width.toDp().value.toDouble())
    for (start in step.starts(`in` = window)) {
        if (start <= window.from) continue
        drawLine(HLText.primary.opacity(HLChartGrid.lineOpacity), Offset(x(start), 0f), Offset(x(start), size.height), HLChartGrid.lineWidth.toPx())
    }
    if (today < window.to) {
        val left = x(today + 1)
        drawRect(HLText.primary.opacity(0.03), Offset(left, 0f), Size(size.width - left, size.height))
    }
    if (window.contains(today)) {
        val at = x(today + 1)
        drawLine(HLText.secondary.opacity(0.7), Offset(at, 0f), Offset(at, size.height), 1.dp.toPx())
    }
}

/** The names over the plot, and "Today" over its line. Which names stand is decided by [TimelineAxisLabels]. [leadingInset] is where the plot that can be seen begins. */
@Composable
fun TimelineAxis(window: TimelineWindow, today: Int, width: Dp, modifier: Modifier = Modifier, leadingInset: Dp = 0.dp) {
    val todayText = localizedString("timeline.today")
    val todayWidth = rememberTextWidth(HLTextRole.chartMark.font)(todayText)
    val measure = rememberTextWidth(HLTextRole.chartAxis.font)
    val labels = remember(window, today, width, leadingInset, todayWidth, measure) {
        TimelineAxisLabels.labels(window, today, width, leadingInset, todayWidth, measure = measure)
    }
    Box(modifier.width(width).height(TimelineMetrics.axisHeight).clearAndSetSemantics {}) {
        for (label in labels) {
            key(label.day) { Text(label.text, HLTextRole.chartAxis, Modifier.offset(x = label.x + TimelineAxisLabels.lineInset).wrapContentHeight(Alignment.Top, unbounded = true), lineLimit = 1) }
        }
        TimelineAxisLabels.todaySpan(window, today, width, todayWidth)?.let {
            Text(todayText, HLTextRole.chartMark, Modifier.offset(x = it.start).wrapContentHeight(Alignment.Top, unbounded = true), lineLimit = 1)
        }
    }
}

// MARK: - Lanes

/** Where a bar stands on its row. [labelX] is where its name begins: the start of the bar, or the edge that can be seen for one that runs in from before. */
private data class PlacedBar(val bar: TimelineBar, val left: Dp, val right: Dp, val labelX: Dp)

/** One row of a lane: thin rounded bars with their name above, a gap where a pause lies, an arrow where the bar goes on, a dot for a single day. */
@Composable
fun TimelineLaneRowView(
    row: TimelineLaneRow,
    window: TimelineWindow,
    width: Dp,
    color: Color,
    modifier: Modifier = Modifier,
    labelInset: Dp = 0.dp,
    rowHeight: Dp = TimelineMetrics.laneRowHeight,
) {
    val measure = rememberTextWidth(HLTextRole.chartMark.font)
    val bars = remember(row, window, width, labelInset) { placedBars(row, window, width, labelInset) }
    val labels = remember(row, bars, width, labelInset, measure) { labels(row, bars, window, width, labelInset, measure) }
    val barTop = rowHeight - TimelineMetrics.barHeight - HLSpace.xxs
    Box(modifier.width(width).height(rowHeight).clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) {
            for (placed in bars) drawBar(placed, barTop.toPx(), color)
            for (mark in row.marks) {
                drawCircle(color, 3.5.dp.toPx(), Offset(markCenter(mark, window, width).toPx(), (rowHeight - 9.dp + 3.5.dp).toPx()))
            }
        }
        for (label in labels) {
            // Right above its own bar or dot, so it never reads as the name of the row above.
            Box(Modifier.offset(x = label.x).width(label.width).height(if (label.isMark) rowHeight - 10.dp else barTop - 1.dp), Alignment.BottomStart) {
                // With its whole line: in a low row only the air above the letters is left out, not what hangs below them.
                Text(label.text, HLTextRole.chartMark, Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true), lineLimit = 1)
            }
        }
    }
}

private fun x(day: Int, window: TimelineWindow, width: Dp): Dp = width * window.fraction(day.toDouble()).toFloat()

private fun markCenter(mark: TimelineMark, window: TimelineWindow, width: Dp): Dp =
    (x(mark.day, window, width) + x(mark.day + 1, window, width)) / 2

private fun placedBars(row: TimelineLaneRow, window: TimelineWindow, width: Dp, labelInset: Dp): List<PlacedBar> {
    val visible = row.bars.filter { !it.isPause }.sortedBy { it.start }.map { bar ->
        val left = maxOf(0.dp, x(bar.start, window, width))
        val right = minOf(width, x(bar.endExclusive, window, width))
        PlacedBar(bar, left, maxOf(left + 2.dp, right), labelX = minOf(maxOf(left, labelInset), maxOf(left, right - 24.dp)))
    }
    // A pause lies over the bar it cuts.
    return visible + row.bars.filter { it.isPause }.map { pause ->
        val left = maxOf(0.dp, x(pause.start, window, width))
        PlacedBar(pause, left, maxOf(left + 2.dp, minOf(width, x(pause.endExclusive, window, width))), labelX = left)
    }
}

/** The names of the bars and the marks, each whole or cut only as the row's own name. */
private fun labels(
    row: TimelineLaneRow,
    bars: List<PlacedBar>,
    window: TimelineWindow,
    width: Dp,
    labelInset: Dp,
    measure: (String) -> Dp,
): List<TimelineRowLabel> {
    val title = row.title
    val ofBars = bars.filter { !it.bar.isPause }.mapNotNull { placed ->
        val text = placed.bar.label ?: return@mapNotNull null
        val isName = !title.isNullOrEmpty() && text.startsWith(title)
        TimelineRowLabels.Candidate(placed.bar.id, anchor = placed.labelX, text = text, short = title.takeIf { isName && it != text }, isRowName = isName)
    }
    val ofMarks = row.marks.mapNotNull { mark ->
        val center = markCenter(mark, window, width)
        mark.label?.let { TimelineRowLabels.Candidate(mark.id, anchor = maxOf(0.dp, center - 3.dp), text = it, isMark = true, endAnchor = center + 3.dp) }
    }
    return TimelineRowLabels.place(ofBars + ofMarks, width, labelInset, measure)
}

private fun DrawScope.drawBar(placed: PlacedBar, barTop: Float, color: Color) {
    val left = placed.left.toPx()
    val width = placed.right.toPx() - left
    val height = TimelineMetrics.barHeight.toPx()
    if (placed.bar.isPause) {
        // The colour of the page cuts the bar under it, a dotted rule runs through.
        drawRect(HLSurface.primary, Offset(left, barTop - 1.dp.toPx()), Size(width, height + 2.dp.toPx()))
        val middle = barTop + height / 2
        val dash = 2.dp.toPx()
        drawLine(color.opacity(0.6), Offset(left, middle), Offset(left + width, middle), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
        return
    }
    val arrow = if (placed.bar.open) 5.dp.toPx() else 0f
    val length = maxOf(2.dp.toPx(), width - arrow)
    drawRoundRect(color.opacity(if (placed.bar.beginsWithChange) 0.95 else 0.8), Offset(left, barTop), Size(length, height), CornerRadius(height / 2))
    if (placed.bar.open) {
        val head = TimelineArrowHead.path(Rect(Offset(left + length, barTop + height / 2 - 3.5.dp.toPx()), Size(arrow, 7.dp.toPx())))
        drawPath(head, color)
    }
}

// MARK: - Value lines

/**
 * One line on the axis all rows share: solid runs, dashed bridges over short
 * gaps, a point for each stretch, hollow from fewer than three readings, a ring
 * around the newest one, and for a marker its reference range behind the points.
 */
@Composable
fun TimelineValueChart(row: TimelineValueRow, window: TimelineWindow, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxSize()) {
    val track = row.track
    val extent = track.domain.endInclusive - track.domain.start
    fun x(day: Double): Float = window.fraction(day).toFloat() * size.width
    fun y(value: Double): Float = size.height * (1 - (value - track.domain.start) / extent).toFloat()
    fun place(points: List<TimelinePlotPoint>) = points.map { Offset(x(it.day), y(it.value)) }
    val low = track.band?.low
    val high = track.band?.high
    if (low != null && high != null) drawRect(row.color.opacity(0.06), Offset(0f, y(high)), Size(size.width, y(low) - y(high)))
    // A faint solid line: dashes on this board mean a gap between two readings, so a bound never borrows them.
    for (bound in listOfNotNull(low, high)) {
        drawLine(row.color.opacity(0.22), Offset(0f, y(bound)), Offset(size.width, y(bound)), HLChartGrid.lineWidth.toPx())
    }
    for (run in track.runs) {
        drawPath(monotonePath(place(run)), row.color, style = Stroke(HLChartStyle.denseLineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val dash = PathEffect.dashPathEffect(HLChartGrid.contextDash.map { it.toPx() }.toFloatArray())
    for (bridge in track.bridges) {
        drawPath(monotonePath(place(bridge)), row.color, style = Stroke(HLChartStyle.secondaryLineWidth.toPx(), cap = StrokeCap.Round, pathEffect = dash))
    }
    for (point in track.points) drawSymbol(row, point, Offset(x(point.day), y(point.value)))
}

private fun DrawScope.drawSymbol(row: TimelineValueRow, point: TimelinePlotPoint, center: Offset) {
    val isLatest = point.id == row.track.latest?.id
    val tint = if (point.isOutOfRange) HLColor.statusWarn else row.color
    val side = when {
        isLatest -> 10.dp
        point.isThin || point.isOutOfRange -> 6.dp
        else -> 5.dp
    }
    // The diastolic value shares the colour of the systolic one and is told apart by its diamond, as on the page of the metric.
    val isDiamond = row.id == "BLOOD_PRESSURE_DIA"
    fun shape(side: Float, color: Color, stroke: Stroke? = null) {
        val rect = Rect(center, side / 2)
        if (isDiamond) {
            if (stroke == null) drawPath(TimelineDiamond.path(rect), color) else drawPath(TimelineDiamond.path(rect), color, style = stroke)
        } else {
            if (stroke == null) drawCircle(color, side / 2, center) else drawCircle(color, side / 2, center, style = stroke)
        }
    }
    val size = side.toPx()
    when {
        isLatest -> {
            shape(size, HLSurface.primary)
            shape(size, tint, Stroke(1.5.dp.toPx()))
            shape(size - 2 * HLSpace.xxs.toPx(), tint)
        }
        point.isThin -> {
            shape(size, HLSurface.primary)
            shape(size, tint, Stroke(1.25.dp.toPx()))
        }
        else -> shape(size, tint)
    }
}

/** The point of the diastolic value: a small square on its corner. */
object TimelineDiamond {
    fun path(rect: Rect): Path = Path().apply {
        moveTo(rect.center.x, rect.top)
        lineTo(rect.right, rect.center.y)
        lineTo(rect.center.x, rect.bottom)
        lineTo(rect.left, rect.center.y)
        close()
    }
}

/** The end of a bar that goes on. Drawn, so it keeps the measure of the bar at every text size. */
object TimelineArrowHead {
    fun path(rect: Rect): Path = Path().apply {
        moveTo(rect.left, rect.top)
        lineTo(rect.right, rect.center.y)
        lineTo(rect.left, rect.bottom)
        close()
    }
}

/** A line without a point in the window: a quiet field with a dashed edge, so the row keeps its place and says so. */
@Composable
fun TimelineNoValueField(color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedRectangle(HLRadius.xs)
    Box(modifier.fillMaxSize().padding(vertical = HLSpace.xs).background(color.opacity(0.06), shape).clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 0.75.dp.toPx()
            val dash = 3.dp.toPx()
            drawRoundRect(
                color.opacity(0.25), Offset(width / 2, width / 2), Size(size.width - width, size.height - width), CornerRadius(HLRadius.xs.toPx()),
                style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
            )
        }
    }
}
// inlined: isLatest, tint, size, LinePoint, series, lines, symbol: drawn in one pass, Swift Charts has no counterpart
// omitted: t_timeline_chart_run_, timeline_chart_run: the name of a series inside Swift Charts
// inlined: HLSpace.xxs 2 of 3, size 0.5: the pause draws its rule itself
// omitted: timeline_chart_day: the name of an axis inside Swift Charts
