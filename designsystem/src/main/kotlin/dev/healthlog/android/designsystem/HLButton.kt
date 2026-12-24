package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What belongs to the button and is no composable: its variants, sizes and height. */
object HLButton {
    /**
     * - [primary]: at most one per screen, the action that completes a flow.
     * - [secondary]: a full-width action beside a primary one, and the retry of an error state.
     * - [destructive]: the destructive commit on the screen that confirms it. Red words in an
     *   outline, no red surface: a destructive action is not the emphasised main action.
     *
     * [ghost] and [restrained] still draw for existing call sites and take no new ones.
     */
    enum class Variant {
        primary,
        secondary,
        ghost,
        destructive,
        restrained,
        ;

        companion object {
            val standard: List<Variant> = listOf(primary, secondary, destructive)
            val retired: List<Variant> = listOf(ghost, restrained)
        }
    }

    /** Height classes of older call sites. New code passes none. */
    enum class Size { regular, compact, large }

    /** How wide the button stands. The caller names the role, never a number. */
    enum class Width {
        /** The whole width it is offered: the action of a sheet or a phone page. */
        full,

        /** An action in a card or a bottom bar: the whole width on the phone, at most [HLLayout.actionMaxWidth] from two modules of page width on. */
        fitted,
    }

    /** What keeps a restrained button calm: no fill, no accent, never higher than the tap target. */
    data class RestrainedContract(val hasFill: Boolean, val monochromeLabel: Boolean, val minHeight: Dp)

    val restrainedContract = RestrainedContract(hasFill = false, monochromeLabel = true, minHeight = 44.dp)

    /** Smallest scale a title shrinks to before it may wrap. */
    internal const val titleMinimumScale = 0.8f

    /** Lines a title of several words may take once it wraps. */
    internal const val wrappedTitleLines = 3

    fun height(variant: Variant = Variant.primary, size: Size = Size.regular, onboarding: Boolean = false): Dp = when {
        variant == Variant.restrained -> restrainedContract.minHeight
        onboarding -> HLLayout.onboardingButtonHeight
        else -> when (size) {
            Size.compact -> HLHitTarget.minimum
            Size.regular -> HLLayout.buttonHeight
            Size.large -> HLLayout.onboardingButtonHeight
        }
    }
}

// omitted: pushesDestination: the push is an action here, the caller adds the route to its router

/**
 * The full-width button. Height, radius, font and colours are not the caller's.
 * The initialisers of iOS are one function: a text is always resolved here, and
 * the form with a destination is an [action] that pushes.
 */
@Composable
fun HLButton(
    title: String,
    modifier: Modifier = Modifier,
    systemImage: String? = null,
    variant: HLButton.Variant = HLButton.Variant.primary,
    size: HLButton.Size = HLButton.Size.regular,
    width: HLButton.Width = HLButton.Width.full,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Button(
        action = {
            if (!isLoading) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                action()
            }
        },
        modifier = modifier.semantics { contentDescription = title },
        enabled = enabled,
        style = PressedScaleStyle,
    ) { HLButtonLabel(title, systemImage = systemImage, variant = variant, size = size, width = width, isLoading = isLoading) }
}

private val PressedScaleStyle = ButtonStyle { interactionSource ->
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !LocalAccessibilityReduceMotion.current) 0.97f else 1f,
        animationSpec = hlAnimation(tween(120, easing = EaseOut)),
        label = "press",
    )
    Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** `true` where buttons take the larger onboarding height. */
val LocalHlButtonOnboardingSize = compositionLocalOf { false }

/** `.hlOnboardingSize()`. Onboarding is the one place that uses it. */
@Composable
fun HlOnboardingSize(content: @Composable () -> Unit) = CompositionLocalProvider(LocalHlButtonOnboardingSize provides true, content = content)
// inlined: haptic 1 of 2: a button with a page behind it and one with an action are the same button here
