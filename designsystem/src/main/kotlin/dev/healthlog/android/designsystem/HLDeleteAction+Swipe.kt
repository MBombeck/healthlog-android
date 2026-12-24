package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.launch

/**
 * What a sideways pull on a row does: its name (for TalkBack and the long-press
 * menu) and the symbol. [keepsRow]: the row stays after it, see
 * [HlSwipeActions]. [tint] is the surface of the button behind [HlSwipeDelete].
 */
class HLSwipeAction(
    val title: String,
    val systemImage: String,
    val tint: Color = HLAccent.userBrandTint,
    val keepsRow: Boolean = false,
    /** `perform` on iOS. */
    val action: () -> Unit,
)

/** `.swipeActions` is drawn by the system on iOS; these are taken from its look, not from a number in the source. */
private object HLSwipeMetrics {
    val width: Dp = 60.dp
    val gap: Dp = HLSpace.sm

    /** How far the row has to go before letting it go deletes. */
    const val fullSwipe = 0.6f
}

/** The one row that stands open. Another one that begins to open closes it. */
private object HLOpenSwipe {
    var close: (() -> Unit)? = null
}

/**
 * `.hlSwipeDelete(_:also:)`: a row of a list goes to the left under the finger
 * and shows what can be done with it, the deletion at the edge. A swipe to the
 * end deletes where nothing is asked. For a screen reader the same are actions
 * of the row: [content] puts the modifier it is given on the element that is read.
 */
@Composable
fun HlSwipeDelete(action: HLDeleteAction, also: List<HLSwipeAction> = emptyList(), content: @Composable (row: Modifier) -> Unit) {
    val runner = remember { HLDeleteRunner() }
    SwipeDelete(action, also, runner, content = content)
    HLDeleteConfirmation(runner)
}

/** The swipe without the question, for a row that asks it once for every way to delete. */
@Composable
internal fun SwipeDelete(
    action: HLDeleteAction,
    also: List<HLSwipeAction>,
    runner: HLDeleteRunner,
    /** What a screen reader is offered besides the deletion. */
    spoken: List<HLSwipeAction> = also,
    content: @Composable (row: Modifier) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    var isPastEnd by remember { mutableStateOf(false) }
    val deletes = HLSwipeAction(action.wordText, action.symbol, HLColor.statusBad) { runner.trigger(action) }
    val actions = listOf(deletes) + also
    val density = LocalDensity.current
    val inset = with(density) { HLLayout.cardInset.toPx() }
    val revealed = with(density) { ((HLSwipeMetrics.width + HLSwipeMetrics.gap) * actions.size + HLSwipeMetrics.gap).toPx() }
    val settle = hlAnimation(UnmeasuredMotion.swipe())
    val isMoved by remember { derivedStateOf { offset.value < 0f } }

    fun close() {
        scope.launch { offset.animateTo(0f, settle) }
    }

    fun perform(chosen: HLSwipeAction) {
        close()
        chosen.action()
    }

    val drag = rememberDraggableState { delta ->
        val lowest = if (action.allowsFullSwipe) -(width + inset * 2) else -revealed
        scope.launch { offset.snapTo((offset.value + delta).coerceIn(lowest, 0f)) }
        val past = action.allowsFullSwipe && -(offset.value + delta) > width * HLSwipeMetrics.fullSwipe
        if (past != isPastEnd) {
            isPastEnd = past
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .draggable(
                drag,
                Orientation.Horizontal,
                onDragStarted = {
                    if (offset.value == 0f) HLOpenSwipe.close?.invoke()
                    HLOpenSwipe.close = ::close
                },
                onDragStopped = { velocity ->
                    if (isPastEnd) {
                        isPastEnd = false
                        offset.animateTo(-(width + inset * 2), settle, velocity)
                        runner.trigger(action)
                        // A question or a refusal leaves the row where it was.
                        offset.animateTo(0f, settle)
                    } else {
                        val opens = velocity < -300f || velocity < 300f && -offset.value > revealed / 2
                        offset.animateTo(if (opens) -revealed else 0f, settle, velocity)
                    }
                },
            ),
    ) {
        Box(Modifier.graphicsLayer { translationX = offset.value }) {
            content(
                Modifier.semantics {
                    customActions = (listOf(deletes) + spoken).map { entry ->
                        CustomAccessibilityAction(entry.title) {
                            perform(entry)
                            true
                        }
                    }
                },
            )
        }
        if (isMoved) {
            // An open row closes under a tap instead of opening its page.
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { close() } })
            Row(
                Modifier.matchParentSize().graphicsLayer { translationX = inset + (revealed + offset.value).coerceAtLeast(0f) },
                Arrangement.spacedBy(HLSwipeMetrics.gap, Alignment.End),
                Alignment.CenterVertically,
            ) {
                for (entry in actions.asReversed()) SwipeButton(entry) { perform(entry) }
                Box(Modifier)
            }
        }
    }
}

@Composable
private fun SwipeButton(entry: HLSwipeAction, action: () -> Unit) = Button(
    action,
    Modifier.semantics { contentDescription = entry.title },
) {
    Box(
        Modifier
            .fillMaxHeight()
            .heightIn(min = HLHitTarget.minimum)
            .widthIn(min = HLSwipeMetrics.width)
            .background(entry.tint, Capsule),
        contentAlignment = Alignment.Center,
    ) { Image(entry.systemImage, font = Font.hlBody.weight(Font.Weight.semibold), foregroundStyle = Color.White) }
}
