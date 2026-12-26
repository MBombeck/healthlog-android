package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLButtonLabel {
    /** How a button that cannot be tapped yet looks. Its words keep at least 3:1, so it can be read before it can be used. */
    enum class DisabledLook { quietSurface, quietWords }

    fun disabledLook(variant: HLButton.Variant): DisabledLook =
        if (variant == HLButton.Variant.primary) DisabledLook.quietSurface else DisabledLook.quietWords

    /** Whether the last form of a title wraps between whole words: at the accessibility sizes. */
    fun wrapsWholeWords(at: DynamicTypeSize): Boolean = at.isAccessibilitySize

    /** A symbol that points onward stands after the word, the way a reader goes; every other one before it. */
    fun iconFollowsTitle(symbol: String): Boolean =
        listOf("chevron.right", "chevron.forward", "arrow.right", "arrow.forward").any { symbol.startsWith(it) }
}

/**
 * What an [HLButton] draws, for a control that brings a button of its own and
 * takes only a label. An action or a push is an [HLButton], never a `Button`
 * around this.
 */
@Composable
fun HLButtonLabel(
    title: String,
    modifier: Modifier = Modifier,
    systemImage: String? = null,
    variant: HLButton.Variant = HLButton.Variant.primary,
    size: HLButton.Size = HLButton.Size.regular,
    width: HLButton.Width = HLButton.Width.full,
    isLoading: Boolean = false,
) {
    val rowSize = LocalHlButtonRowSize.current
    // A button in a small row is the compact form whatever it was given.
    val size = if (rowSize == HLButtonRowSize.small) HLButton.Size.compact else size
    // Null keeps the whole width: a full button always, a fitted one on the phone.
    val widthLimit = if (width == HLButton.Width.fitted) LocalDynamicTypeSize.current.let { typeSize -> pageWidthAnswer(typeSize) { HLLayout.actionWidthLimit(it, typeSize) } } else null
    val isEnabled = LocalIsEnabled.current
    val onboardingSize = LocalHlButtonOnboardingSize.current && rowSize != HLButtonRowSize.small
    val shape = RoundedRectangle(HLRadius.md)
    val ink = textForegroundStyle(variant, isEnabled)
    Box(
        modifier
            .widthIn(max = widthLimit ?: Dp.Unspecified)
            .fillMaxWidth()
            .clip(shape)
            .background(background(variant, isEnabled))
            .strokeBorder(HLText.tertiary.opacity(0.25), 1.dp, shape)
            .padding(horizontal = if (rowSize == HLButtonRowSize.small) HLSpace.md else HLSpace.lg)
            .heightIn(min = HLButton.height(variant, size, onboardingSize)),
        contentAlignment = Alignment.Center,
    ) {
        TextEnvironment(font = font(variant, size, onboardingSize), foregroundStyle = ink) {
            val beat = hlAnimation(tween<Float>(120, easing = EaseOut))
            AnimatedContent(
                isLoading,
                transitionSpec = { fadeIn(beat) togetherWith fadeOut(beat) using null },
                contentAlignment = Alignment.Center,
                label = "loading",
            ) { LabelContent(title, systemImage, it, spinnerTint(variant)) }
        }
    }
}

/**
 * The first form that fits: symbol and title on one line, then the title
 * alone, then the title a little smaller. Only a title that still does not fit
 * wraps. A running button keeps its spinner and gives up the title instead.
 */
@Composable
private fun LabelContent(title: String, icon: String?, isLoading: Boolean, spinnerTint: Color) {
    val typeSize = LocalDynamicTypeSize.current
    val oneLineTitle = @Composable { Text(title, lineLimit = 1) }
    if (isLoading) {
        val spinner = @Composable { ProgressView(controlSize = ControlSize.small, tint = spinnerTint) }
        ViewThatFits(
            forms = listOf<@Composable () -> Unit>(
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        spinner()
                        oneLineTitle()
                    }
                },
                spinner,
            ),
        )
        return
    }
    ViewThatFits(
        forms = buildList<@Composable () -> Unit> {
            if (icon != null) {
                add {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        if (HLButtonLabel.iconFollowsTitle(icon)) {
                            oneLineTitle()
                            Image(icon)
                        } else {
                            Image(icon)
                            oneLineTitle()
                        }
                    }
                }
            }
            add(oneLineTitle)
            // At the accessibility sizes a title is not shrunk, it wraps.
            if (!typeSize.isAccessibilitySize) {
                add {
                    HLShrunkIdealWidth(factor = HLButton.titleMinimumScale) {
                        Text(title, lineLimit = 1, minimumScaleFactor = HLButton.titleMinimumScale, multilineTextAlignment = TextAlign.Center)
                    }
                }
            }
            add {
                if (HLButtonLabel.wrapsWholeWords(typeSize)) {
                    HLWholeWordText(title, Modifier.padding(vertical = HLSpace.xs), LocalFont.current, alignment = Alignment.CenterHorizontally)
                } else {
                    Text(
                        title,
                        Modifier.padding(vertical = HLSpace.xs),
                        lineLimit = HLButton.wrappedTitleLines,
                        minimumScaleFactor = HLButton.titleMinimumScale,
                        multilineTextAlignment = TextAlign.Center,
                    )
                }
            }
        },
    )
}

private fun font(variant: HLButton.Variant, size: HLButton.Size, onboardingSize: Boolean): Font = when {
    variant == HLButton.Variant.restrained -> Font.hlSubhead
    onboardingSize -> Font.hlTitle3
    else -> when (size) {
        HLButton.Size.compact -> Font.hlSubhead
        HLButton.Size.regular -> Font.hlHeadline
        HLButton.Size.large -> Font.hlTitle3
    }
}

/** Only the primary button has a fill, the ink of the appearance. The others stand in the hairline. */
private fun background(variant: HLButton.Variant, isEnabled: Boolean): Color = when {
    !isEnabled ->
        if (HLButtonLabel.disabledLook(variant) == HLButtonLabel.DisabledLook.quietSurface) HLSurface.tertiary else Color.Transparent
    variant == HLButton.Variant.primary -> HLText.primary
    else -> Color.Transparent
}

private fun textForegroundStyle(variant: HLButton.Variant, isEnabled: Boolean): Color = when {
    !isEnabled -> HLText.secondary
    else -> when (variant) {
        HLButton.Variant.primary -> primaryForegroundColor
        HLButton.Variant.destructive -> HLColor.statusBad
        HLButton.Variant.secondary, HLButton.Variant.ghost -> HLText.primary
        HLButton.Variant.restrained -> HLText.secondary
    }
}

/** White on the dark ink of the light appearance; on the light ink of the dark one the inverse of the ink. */
private val primaryForegroundColor: Color
    get() {
        val ratio = HLContrastClamp.contrastRatio(foreground = Color.White, background = HLText.primary)
        return if (ratio < HLContrastClamp.wcagAATextRatio) SystemColor.systemBackground else Color.White
    }

/** The spinner takes the colour of the label it stands beside. */
private fun spinnerTint(variant: HLButton.Variant): Color = when (variant) {
    HLButton.Variant.primary -> primaryForegroundColor
    HLButton.Variant.destructive -> HLColor.statusBad
    // The tint of the app's root.
    HLButton.Variant.secondary, HLButton.Variant.ghost -> HLText.primary
    HLButton.Variant.restrained -> HLText.secondary
}
