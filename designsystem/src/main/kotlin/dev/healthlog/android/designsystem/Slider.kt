package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * `Slider(value:in:step:)` on the steps [range]: a tap or a finger that moves
 * sideways sets it, one that moves up or down scrolls the page. Read as [label]
 * with [spoken], and changed by the volume gesture of a screen reader.
 */
@Composable
fun Slider(value: Int, range: IntRange, onChange: (Int) -> Unit, label: String, spoken: String, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val steps = (range.last - range.first).coerceAtLeast(1)
    val shown by animateFloatAsState((value - range.first).toFloat() / steps, hlAnimation(tween(120, easing = EaseOut)), label = "thumb")
    val current by rememberUpdatedState(value)
    val set by rememberUpdatedState { next: Int ->
        val step = next.coerceIn(range)
        if (step != current) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onChange(step)
        }
    }
    val tint = HLAccent.userBrandTint
    val direction = LocalLayoutDirection.current
    Spacer(
        modifier
            .fillMaxWidth()
            .height(HLHitTarget.minimum)
            .semantics {
                contentDescription = label
                stateDescription = spoken
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), steps - 1)
                setProgress {
                    set(it.roundToInt())
                    true
                }
            }
            .pointerInput(range, direction) {
                fun step(at: Offset): Int {
                    val radius = thumb.toPx() / 2
                    val share = (at.x - radius) / (size.width - 2 * radius).coerceAtLeast(1f)
                    return range.first + ((if (direction == LayoutDirection.Rtl) 1 - share else share) * steps).roundToInt()
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (start == null) {
                        if (currentEvent.changes.all { it.changedToUp() }) set(step(down.position))
                        return@awaitEachGesture
                    }
                    set(step(start.position))
                    horizontalDrag(start.id) { change ->
                        set(step(change.position))
                        change.consume()
                    }
                }
            }
            .drawBehind {
                val radius = thumb.toPx() / 2
                val line = 6.dp.toPx()
                val middle = size.height / 2
                val x = radius + shown * (size.width - 2 * radius)
                val round = CornerRadius(line / 2)
                drawRoundRect(HLSurface.tertiary, Offset(0f, middle - line / 2), Size(size.width, line), round)
                drawRoundRect(tint, Offset(0f, middle - line / 2), Size(x, line), round)
                val shadow = Offset(x, middle + 1.dp.toPx())
                val halo = radius + 3.dp.toPx()
                drawCircle(Brush.radialGradient(0.8f to Color.Black.opacity(0.18), 1f to Color.Transparent, center = shadow, radius = halo), halo, shadow)
                drawCircle(Color.White, radius, Offset(x, middle))
            },
    )
}

private val thumb = 26.dp
