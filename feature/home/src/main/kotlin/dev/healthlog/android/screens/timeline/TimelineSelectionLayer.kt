package dev.healthlog.android.screens.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.math.abs

/**
 * The chosen stretch across every row, and the way to choose it: a tap on a
 * moment, or a press and drag along the axis. Two fingers zoom the axis around
 * the point between them, a sideways swipe moves it, an upright one stays the
 * page's scroll. Only this layer and the summary follow the choice.
 */
@Composable
fun TimelineSelectionLayer(store: TimelineStore, window: TimelineWindow, bucket: TimelineBucket, width: Dp, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(window)
    val currentBucket by rememberUpdatedState(bucket)
    OnChange(store.selectedDay?.let { TimelineDay.bucketStart(it, bucket) }) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    Box(
        modifier.width(width).fillMaxHeight().clearAndSetSemantics {}.pointerInput(store) {
            timelineGestures(
                onSelect = { x -> TimelineSelectionLayer.select(store, current, currentBucket, fraction = x / size.width.toDouble()) },
                window = { current },
                onZoom = { start, scale, anchor -> store.zoom(from = start, scale = scale, anchor = anchor / size.width.toDouble()) },
                onPan = { start, distance -> store.pan(from = start, days = TimelineSelectionLayer.days(distance.toDouble(), size.width.toDouble(), start.span)) },
            )
        },
    ) {
        store.summaryDay?.let { day ->
            val (left, wide) = TimelineSelectionLayer.bandRange(day, bucket, window, width)
            Box(Modifier.offset(x = left).width(wide).fillMaxHeight().background(HLText.primary.opacity(0.06), RoundedRectangle(HLRadius.xs)))
        }
    }
}

object TimelineSelectionLayer {
    /** How long the finger rests before it scrubs along the axis. */
    const val holdMillis = 250L

    /** How far it may drift meanwhile; more is a scroll. */
    val allowableMovement: Dp = 10.dp

    /** The stretch that holds [day], where it begins and how wide it is, at least 6 points. */
    fun bandRange(day: Int, bucket: TimelineBucket, window: TimelineWindow, width: Dp): Pair<Dp, Dp> {
        val first = TimelineDay.bucketStart(day, bucket)
        val left = width * window.fraction(maxOf(first, window.from).toDouble()).toFloat()
        val right = width * window.fraction(minOf(TimelineDay.bucketAfter(first, bucket), window.to + 1).toDouble()).toFloat()
        val wide = maxOf(6.dp, right - left)
        return minOf(left, width - wide) to wide
    }

    /** The content follows the finger, so the axis moves the other way. */
    fun days(forSwipe: Double, width: Double, span: Int): Int = if (width > 0) (-forSwipe / width * span).rounded().toInt() else 0

    /** Whether a movement reads as sideways. */
    fun isSideways(movement: Offset): Boolean = abs(movement.x) > abs(movement.y) * 1.5f

    /** The day under the finger. A move inside the same stretch changes nothing. */
    internal fun select(store: TimelineStore, window: TimelineWindow, bucket: TimelineBucket, fraction: Double) {
        val day = window.day(atFraction = fraction)
        if (store.selectedDay?.let { TimelineDay.bucketStart(it, bucket) } != TimelineDay.bucketStart(day, bucket)) store.selectedDay = day
    }
}

/** One finger after the other: whichever gesture the first movement reads as has the rest of it. */
private suspend fun PointerInputScope.timelineGestures(
    onSelect: (Float) -> Unit,
    window: () -> TimelineWindow,
    onZoom: (TimelineWindow, Double, Double) -> Unit,
    onPan: (TimelineWindow, Float) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val slop = maxOf(viewConfiguration.touchSlop, TimelineSelectionLayer.allowableMovement.toPx())
    var mode = Mode.undecided

    // Until the finger moves, lifts, gets company or has rested long enough.
    suspend fun AwaitPointerEventScope.decide(): Mode {
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (event.changes.any { it.isConsumed }) return Mode.none
            if (pressed.size >= 2) return Mode.zoom
            val change = event.changes.firstOrNull { it.id == down.id } ?: return Mode.none
            if (!change.pressed) {
                change.consume()
                return Mode.tap
            }
            val movement = change.position - down.position
            if (movement.getDistance() > slop) return if (TimelineSelectionLayer.isSideways(movement)) Mode.pan else Mode.none
        }
    }
    try {
        mode = withTimeout(TimelineSelectionLayer.holdMillis) { decide() }
    } catch (_: PointerEventTimeoutCancellationException) {
        mode = Mode.scrub
        onSelect(down.position.x)
    }
    if (mode == Mode.tap) return@awaitEachGesture onSelect(down.position.x)
    if (mode == Mode.none || mode == Mode.undecided) return@awaitEachGesture

    var start = window()
    var origin = currentEvent.changes.firstOrNull { it.id == down.id }?.position ?: down.position
    var spread = currentEvent.calculateCentroidSize(useCurrent = true)
    var anchor = currentEvent.calculateCentroid(useCurrent = true)
    while (true) {
        // Before the page hears of it, or it would begin to scroll under the finger.
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        if (pressed.size >= 2 && mode != Mode.zoom) {
            mode = Mode.zoom
            start = window()
            spread = event.calculateCentroidSize(useCurrent = true)
            anchor = event.calculateCentroid(useCurrent = true)
        } else if (pressed.size == 1 && mode == Mode.zoom) {
            // One of the two fingers has gone: the other one moves the axis from here.
            mode = Mode.pan
            start = window()
            origin = pressed[0].position
        }
        when (mode) {
            Mode.scrub -> onSelect(pressed[0].position.x.coerceIn(0f, size.width.toFloat()))
            Mode.pan -> onPan(start, pressed[0].position.x - origin.x)
            Mode.zoom -> if (spread > 0f) onZoom(start, (event.calculateCentroidSize(useCurrent = true) / spread).toDouble(), anchor.x.toDouble())
            Mode.undecided, Mode.tap, Mode.none -> Unit
        }
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    }
}

private enum class Mode { undecided, tap, scrub, pan, zoom, none }

// MARK: - What is read aloud

/** A line as one element: its name, its newest value and the direction of the last step. */
fun Modifier.timelineValueAccessibility(row: TimelineValueRow): Modifier = clearAndSetSemantics {
    contentDescription = row.title
    stateDescription = TimelineAccessibility.value(row)
}

/** A lane as one element: its name and what it holds in the window. */
fun Modifier.timelineLaneAccessibility(lane: TimelineLaneTrack, wording: TimelineWording): Modifier = clearAndSetSemantics {
    contentDescription = wording.title(forLane = lane.key)
    stateDescription = TimelineAccessibility.value(lane)
}

object TimelineAccessibility {
    fun value(row: TimelineValueRow): String {
        val latest = row.latest ?: return localized("timeline.values.noneInWindow")
        return listOfNotNull(latest, row.trend, range(row.track.band)).joinToString(", ")
    }

    /** The reference range of a marker in words. */
    fun range(band: TimelineLabBand?): String? {
        fun number(value: Double) = HLNumberFormat.decimalMaximumFractionDigits(value, 2)
        val low = band?.low
        val high = band?.high
        return when {
            low != null && high != null -> localized("timeline.labs.rangeBetween %@ %@", number(low), number(high))
            high != null -> localized("timeline.labs.rangeUpTo %@", number(high))
            low != null -> localized("timeline.labs.rangeFrom %@", number(low))
            else -> null
        }
    }

    /** Every bar and every mark with its days, one after the other. */
    fun value(lane: TimelineLaneTrack): String = lane.rows.flatMap { row ->
        row.bars.filter { !it.isPause }.map { "${name(it, row)}, ${span(it)}" } + row.marks.map { "${it.label.orEmpty()}, ${day(it.day)}" }
    }.joinToString("; ")

    /** A later piece says only its dose: the name of the medication goes first. */
    private fun name(of: TimelineBar, `in`: TimelineLaneRow): String {
        val title = `in`.title
        val label = of.label ?: return title.orEmpty()
        return if (title == null || label.startsWith(title)) label else "$title $label"
    }

    private fun span(bar: TimelineBar): String =
        if (bar.open) localized("timeline.selection.since %@", day(bar.start))
        else localized("timeline.selection.range %@ %@", day(bar.start), day(bar.endExclusive - 1))

    fun day(number: Int): String = HLDateFormat.date(TimelineDay.date(number), style = HLDateFormat.Style.abbreviated)
}

// omitted: TimelineValueChartDescriptor, makeChartDescriptor, t_timeline_chart_day, timeline_chart_day: an audio graph, which TalkBack has no counterpart for; the row reads its value, its trend and its range
// omitted: TimelineSidewaysPan, TimelineHoldScrub, makeUIGestureRecognizer, handleUIGestureRecognizerAction, makeCoordinator, Coordinator, gestureRecognizerShouldBegin, onChange, onEnd: recognisers of UIKit; timelineGestures reads the same fingers
// inlined: holdDuration: TimelineSelectionLayer.holdMillis
// inlined: updateChartDescriptor: a wrapper UIKit asks for
