package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The rules of a card that is put away sideways, as plain values. Lengths in the unit of the caller. */
object HLSwipeToDismiss {
    /** Share of the card's width past which letting go puts it away: a decision, not a graze. */
    const val threshold = 0.5f

    /** A flick whose predicted end lies this far out puts it away too. */
    const val flickShare = 1.6f

    /** A flick only counts once the card has really been moved. */
    const val flickMinimumShare = 0.25f

    /** The card travels a little less than the finger, which reads as mass, not as lag. */
    const val resistance = 0.85f

    /** Movement before the gesture decides on an axis, in dp. */
    const val decisionDistance = 16f

    /** Sideways counts only when it is this many times the vertical part. */
    const val sidewaysRatio = 2f

    /** The symbol under a pulled card. */
    const val symbol = "checkmark"

    /** SwiftUI predicts the end of a drag a quarter of a second on. */
    internal const val prediction = 0.25f

    enum class Axis { horizontal, vertical }

    /** The axis a drag locks to, null while it is still too short to tell. Anything not clearly sideways belongs to the page's scrolling. */
    fun axis(width: Float, height: Float): Axis? {
        val (dx, dy) = abs(width) to abs(height)
        return if (maxOf(dx, dy) < decisionDistance) null else if (dx >= dy * sidewaysRatio) Axis.horizontal else Axis.vertical
    }

    /** Where the card sits for a finger travel. */
    fun resistedOffset(translation: Float): Float = translation * resistance

    /** Whether the pull has gone past the threshold: the moment of the light haptic and of the full symbol. */
    fun isPastThreshold(offset: Float, width: Float): Boolean = width > 0 && abs(offset) >= width * threshold

    /** Whether letting go puts the card away: past the threshold, or a flick toward the same side whose predicted end leaves the card. */
    fun dismisses(offset: Float, predictedEnd: Float, width: Float): Boolean = when {
        width <= 0 || offset == 0f -> false
        isPastThreshold(offset, width) -> true
        abs(offset) < width * flickMinimumShare -> false
        else -> (predictedEnd > 0) == (offset > 0) && abs(predictedEnd) >= width * flickShare
    }

    /** How visible the symbol under the card is: it comes in with the pull and is fully there at the threshold. */
    fun symbolOpacity(offset: Float, width: Float): Float = if (width <= 0) 0f else minOf(1f, abs(offset) / (width * threshold))
}

/**
 * `true` inside a swipeable card while a sideways pull is under way or the card
 * is leaving (`hlSwipeIsActive`). A button that is the card itself ignores the
 * touch that ends a swipe.
 */
val LocalHlSwipeIsActive = compositionLocalOf { false }

/**
 * `.hlSwipeToDismiss(…)`: a card that is put away like a mail: it follows the
 * finger to either side, past half its width or on a quick flick it leaves and
 * [onDismiss] runs; short of that it springs back. Under it a quiet symbol
 * shows while it is pulled. The same is offered as a named action and in the
 * long-press menu: [content] puts the modifier it is given on the element that
 * is read. With animations turned off the card does not move, it fades.
 */
@Composable
fun HlSwipeToDismiss(
    isEnabled: Boolean = true,
    title: String = localizedString("Hide"),
    systemImage: String = HLSwipeToDismiss.symbol,
    onDismiss: () -> Unit,
    content: @Composable (card: Modifier) -> Unit,
) {
    val action = HLSwipeAction(title, systemImage, action = onDismiss)
    HlSwipeActions(leading = action, trailing = action, isEnabled = isEnabled, content = content)
}

/**
 * `.hlSwipeActions(…)`: a row with one action on each side: pulled to the right
 * it shows [leading] and runs it, pulled to the left [trailing]. A side without
 * an action does not move. Same rules as [HlSwipeToDismiss].
 */
@Composable
fun HlSwipeActions(leading: HLSwipeAction?, trailing: HLSwipeAction?, isEnabled: Boolean = true, content: @Composable (row: Modifier) -> Unit) {
    if (!isEnabled || (leading == null && trailing == null)) return content(Modifier)
    val scope = rememberCoroutineScope()
    val pull = remember { HLSwipePull(scope) }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val currentLeading by rememberUpdatedState(leading)
    val currentTrailing by rememberUpdatedState(trailing)
    // A both-sides action is offered once.
    val named = when {
        leading == null || trailing == null -> listOfNotNull(leading, trailing)
        leading.systemImage == trailing.systemImage && leading.keepsRow == trailing.keepsRow -> listOf(leading)
        else -> listOf(trailing, leading)
    }
    val isActive by remember { derivedStateOf { pull.isActive } }
    val toRight by remember { derivedStateOf { pull.offset >= 0 } }
    OnChange(pull.isPastThreshold) { _, past -> if (past) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    val spoken = Modifier.semantics {
        customActions = named.map { entry ->
            CustomAccessibilityAction(entry.title) {
                entry.action()
                true
            }
        }
    }
    ContextMenu(speaksEntries = false, { for (action in named) Button(action.title, action.systemImage, action = action.action) }, isEnabled = !isActive) {
        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { pull.width = it.width.toFloat() }
                .pointerInput(Unit) {
                    val dp = density
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (pull.isLeaving) return@awaitEachGesture
                        val velocity = VelocityTracker().apply { addPointerInputChange(down) }
                        var axis: HLSwipeToDismiss.Axis? = null
                        var end = 0f
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            // Somebody else has the finger: the page scrolls.
                            if (axis == null && change.isConsumed) return@awaitEachGesture
                            velocity.addPointerInputChange(change)
                            val moved = change.position - down.position
                            if (axis == null) axis = HLSwipeToDismiss.axis(moved.x / dp, moved.y / dp)
                            if (axis == HLSwipeToDismiss.Axis.vertical) return@awaitEachGesture
                            if (axis == HLSwipeToDismiss.Axis.horizontal) {
                                end = moved.x
                                val pulled = HLSwipeToDismiss.resistedOffset(moved.x)
                                pull.drag(if ((if (pulled >= 0) currentLeading else currentTrailing) == null) 0f else pulled)
                                change.consume()
                            }
                            if (!change.pressed) break
                        }
                        if (axis != HLSwipeToDismiss.Axis.horizontal) return@awaitEachGesture
                        val action = if (pull.offset >= 0) currentLeading else currentTrailing
                        val predicted = HLSwipeToDismiss.resistedOffset(end + velocity.calculateVelocity().x * HLSwipeToDismiss.prediction)
                        if (action == null || !HLSwipeToDismiss.dismisses(pull.offset, predicted, pull.width)) {
                            pull.springBack(reduceMotion)
                        } else if (action.keepsRow) {
                            pull.springBack(reduceMotion)
                            action.action()
                        } else {
                            pull.leave(reduceMotion, (HLSpace.xxxl).toPx(), action.action)
                        }
                    }
                },
        ) {
            val shown = if (toRight) leading else trailing
            if (isActive && shown != null) {
                Box(Modifier.matchParentSize().padding(horizontal = HLSpace.xl), if (toRight) Alignment.CenterStart else Alignment.CenterEnd) {
                    Image(
                        shown.systemImage,
                        Modifier.graphicsLayer { alpha = HLSwipeToDismiss.symbolOpacity(pull.offset, pull.width) }.clearAndSetSemantics {},
                        Font.hlIcon(HLIconSize.lg), HLText.secondary,
                    )
                }
            }
            Box(
                Modifier.graphicsLayer {
                    translationX = if (reduceMotion) 0f else pull.offset
                    // With animations turned off the pull shows as fading, not as travel.
                    alpha = pull.presence * if (reduceMotion) 1f - 0.5f * HLSwipeToDismiss.symbolOpacity(pull.offset, pull.width) else 1f
                },
            ) { CompositionLocalProvider(LocalHlSwipeIsActive provides isActive) { content(spoken) } }
        }
    }
}

/** The finger's sideways travel; with animations turned off only its measure. */
private class HLSwipePull(private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(0f)
        private set
    private val fade = Animatable(1f)
    private var way: Job? = null
    var width by mutableFloatStateOf(0f)
    var isLeaving by mutableStateOf(false)
        private set
    var isPastThreshold by mutableStateOf(false)
        private set
    private var isHeld by mutableStateOf(false)

    val presence: Float get() = fade.value
    val isActive: Boolean get() = isHeld || isLeaving || offset != 0f

    fun drag(to: Float) {
        isHeld = true
        isPastThreshold = HLSwipeToDismiss.isPastThreshold(to, width)
        way?.cancel()
        offset = to
    }

    /** Back with a settled spring: heavy, no bounce-back flick. */
    fun springBack(reduceMotion: Boolean) {
        isPastThreshold = false
        isHeld = false
        if (reduceMotion) offset = 0f else way = scope.launch { go(0f, swiftUISpring(response = 0.42, dampingFraction = 0.82, visibilityThreshold = 0.5f)) }
    }

    /** Out to the side it was pulled to (or faded), then the action. */
    fun leave(reduceMotion: Boolean, past: Float, action: () -> Unit) {
        isLeaving = true
        val side = if (offset >= 0) 1 else -1
        scope.launch {
            if (reduceMotion) {
                withContext(RunsWithoutMotion) { fade.animateTo(0f, tween(250, easing = EaseOut)) }
            } else {
                // Critically damped: put away rather than flung.
                launch { fade.animateTo(0f, swiftUISpring(response = 0.5, dampingFraction = 1.0)) }
                go(side * (width + past), swiftUISpring(response = 0.5, dampingFraction = 1.0, visibilityThreshold = 0.5f))
            }
            action()
        }
    }

    private suspend fun go(target: Float, spring: AnimationSpec<Float>) = animate(offset, target, animationSpec = spring) { value, _ -> offset = value }
}

// inlined: perform: action of HLSwipeAction
// omitted: HLSwipeToDismissModifier, swipeable: HlSwipeActions
// inlined: cardOpacity: the layer of the card
// inlined: namedActions: named
