package dev.healthlog.android.designsystem

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * The press of a tile, a card or a row: it gives a little under the finger and
 * ticks once. With animations turned off it stays still and only ticks.
 *
 * iOS also says here what a pointer does over the surface; [Hover] keeps the
 * two cases because they press differently.
 */
class HLPressableButtonStyle(val hover: Hover = Hover.highlight) : ButtonStyle {
    enum class Hover {
        /** A control or a row. */
        highlight,

        /** A card or a tile. */
        lift,
    }

    // omitted: effect: a pointer over a tablet screen gets Android's own hover

    @Suppress("ModifierFactoryExtensionFunction")
    @Composable
    override fun modifier(interactionSource: InteractionSource): Modifier {
        val isPressed by interactionSource.collectIsPressedAsState()
        val haptics = LocalHapticFeedback.current
        // Only when the finger goes down: one tap is felt once.
        OnChange(isPressed) { _, pressed -> if (pressed) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
        if (LocalAccessibilityReduceMotion.current) return Modifier
        val scale by animateFloatAsState(scale(isPressed), pressAnimation(isPressed), label = "press")
        return Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }

    private fun scale(isPressed: Boolean): Float = when {
        !isPressed -> 1f
        hover == Hover.lift -> cardPressedScale
        else -> 0.97f
    }

    /** Down at once, back with a soft spring. A card sinks in and comes up more slowly, it has weight. */
    private fun pressAnimation(isPressed: Boolean): FiniteAnimationSpec<Float> = when (hover) {
        Hover.lift -> if (isPressed) tween(140, easing = EaseOut) else swiftUISpring(response = 0.45, dampingFraction = 0.78, visibilityThreshold = stopsWithin)
        Hover.highlight ->
            if (isPressed) {
                swiftUISnappy(duration = 0.016, visibilityThreshold = stopsWithin)
            } else {
                swiftUISpring(response = 0.3, dampingFraction = 0.7, visibilityThreshold = stopsWithin)
            }
    }

    companion object {
        /** How far a card gives: a touch more than a control. */
        const val cardPressedScale = 0.965f

        /** The whole way is 0.03. The usual 0.01 cut the way back off after a third of its time and took the soft end with it. */
        private const val stopsWithin = 0.0005f

        /** `.buttonStyle(.hlRow)`: a data row that is a button as a whole. */
        val hlRow: ButtonStyle = HLPressableButtonStyle(Hover.highlight)
    }
}

/** `.hlPressable(hover:)` */
fun hlPressable(hover: HLPressableButtonStyle.Hover = HLPressableButtonStyle.Hover.highlight): ButtonStyle = HLPressableButtonStyle(hover)

// omitted: HLRadius.card 0 of 1: the shape of the pointer effect of iPadOS
