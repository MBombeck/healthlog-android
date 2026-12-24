package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Reading a chart with the finger: the line at the nearest reading, its point, and a callout that stays inside the chart. */
object HLChartScrubber {
    /** Area of the chosen point, in square points, as Swift Charts counts it. */
    internal const val selectionSymbolSize = 120f

    internal val haptic: HapticFeedbackType get() = HapticFeedbackType.SegmentTick

    /** The reading nearest to [to]. */
    fun <P> nearest(to: Instant, points: List<P>, date: (P) -> Instant): P? = points.minByOrNull { abs(date(it).timeIntervalSince(to)) }

    /** Swift: `marks(selectedDate:in:date:value:secondary:callout:)`, the drawn part. */
    fun DrawScope.drawSelection(proxy: HLChartProxy, date: Instant, value: Double, secondary: Double? = null) {
        val x = proxy.x(date)
        drawLine(
            HLChartTints.seriesMid, Offset(x, 0f), Offset(x, size.height), HLChartGrid.thresholdWidth.toPx(),
            pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()),
        )
        val radius = sqrt(selectionSymbolSize / PI).toFloat().dp.toPx()
        drawCircle(HLChartTints.series, radius, Offset(x, proxy.y(value)))
        if (secondary != null) drawCircle(HLChartTints.seriesLow, radius, Offset(x, proxy.y(secondary)))
    }

    /** Puts a callout over the chosen date, at the top of the chart and never past its edges (`overflowResolution: .fit(to: .chart)`). */
    fun Modifier.overSelection(proxy: HLChartProxy, date: Instant): Modifier = layout { measurable, constraints ->
        val callout = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val edge = -proxy.origin.x.roundToInt()
        val left = (proxy.x(date) - callout.width / 2).roundToInt().coerceIn(edge, maxOf(edge, constraints.maxWidth - callout.width))
        layout(constraints.maxWidth, callout.height) { callout.place(left, -proxy.origin.y.roundToInt()) }
    }

    // inlined: marks: drawSelection draws the line and the points, overSelection places the callout
    // omitted: chart_scrubber_selection, t_value_8e37: names of the marks for Audio Graphs of iOS; the chart speaks its own description
    // omitted: hoverDate: a pointer over the chart is not followed, a mouse drags like a finger; a tap reads its date in hlChartScrub
}

/**
 * What a tap on a chart does for the card around it (`hlChartTap`). Set by a
 * card that opens its chart on the whole screen; a chart whose own tap picks a
 * point leaves it alone.
 */
val LocalHlChartTap = compositionLocalOf<(() -> Unit)?> { null }

object HLScrubCallout {
    val surface: Color get() = HLColor.surfaceElevated
    val maxWidth: Dp = 220.dp

    fun spokenText(title: String, value: String, unit: String?, marksRecord: Boolean): String {
        val reading = listOfNotNull(value, unit).filter { it.isNotEmpty() }.joinToString(" ")
        val record = if (marksRecord) ", " + localized("Personal best") else ""
        return "$title, $reading$record"
    }
}

/** What the chart says about the reading under the finger. */
@Composable
fun HLScrubCallout(title: String, value: String, modifier: Modifier = Modifier, unit: String? = null, marksRecord: Boolean = false) {
    Column(
        modifier
            .clearAndSetSemantics { contentDescription = HLScrubCallout.spokenText(title, value, unit, marksRecord) }
            .widthIn(max = HLScrubCallout.maxWidth)
            .background(HLScrubCallout.surface, RoundedRectangle(HLRadius.md))
            .padding(HLSpace.sm),
        verticalArrangement = Arrangement.spacedBy(HLSpace.xxs),
    ) {
        Text(title, HLTextRole.chartAxis)
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            Text(value, Modifier.alignByBaseline(), Font.hlMetric(Font.TextStyle.title3).monospacedDigit(), HLText.primary)
            if (!unit.isNullOrEmpty()) Text(unit, HLTextRole.chartAxis, Modifier.alignByBaseline())
            if (marksRecord) Image("star.fill", Modifier.alignByBaseline(), Font.hlIcon(HLIconSize.xs, Font.Weight.bold), HLText.primary)
        }
    }
}

/**
 * `.hlChartScrub(_:)`: a finger that moves sideways over the plot chooses a
 * date, one that moves up or down scrolls the page. Each new reading ticks and
 * is spoken with [announcement] while a screen reader runs. A tap beside the
 * scrub chooses a point for a page that shows more about it ([onPick]), or
 * opens the chart where it has nothing to pick ([LocalHlChartTap]).
 */
@Suppress("DEPRECATION") // announceForAccessibility: a live region would also speak while the finger is still moving
@Composable
fun Modifier.hlChartScrub(selectedDate: Instant?, proxy: HLChartProxy?, onSelect: (Instant?) -> Unit, announcement: (Instant) -> String? = { null }, onPick: ((Instant) -> Unit)? = null): Modifier {
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val current by rememberUpdatedState(proxy)
    val select by rememberUpdatedState(onSelect)
    val pick by rememberUpdatedState(onPick)
    val cardTap by rememberUpdatedState(LocalHlChartTap.current)
    OnChange(selectedDate) { _, date ->
        haptics.performHapticFeedback(HLChartScrubber.haptic)
        if (date != null) announcement(date)?.let(view::announceForAccessibility)
    }
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start == null) {
                // Lifted where it came down and nobody else took it: a tap.
                val up = currentEvent.changes.firstOrNull { it.id == down.id }
                val moved = up == null || (up.position - down.position).getDistance() > viewConfiguration.touchSlop
                if (moved || up.pressed || up.isConsumed || up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                val picks = pick
                if (picks != null) current?.date(atX = up.position.x)?.let(picks) else cardTap?.invoke()
                return@awaitEachGesture
            }
            select(current?.date(atX = start.position.x))
            horizontalDrag(start.id) { change ->
                select(current?.date(atX = change.position.x))
                change.consume()
            }
            select(null)
        }
    }
}

// inlined: HLSpace.xs 1 of 2: overSelection sets the callout this far above the plot
// inlined: HLChartTap, action: LocalHlChartTap holds the action itself
