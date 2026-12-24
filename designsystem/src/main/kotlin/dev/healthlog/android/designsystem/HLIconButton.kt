package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where an icon button sits decides how it is drawn. */
enum class HLIconButtonStyle {
    /** In the content: the symbol alone. */
    plain,

    /** In a tab header without a navigation bar: the symbol in a glass circle. */
    bar,
}

/** How large the symbol is drawn. The tap area is 44 pt either way. */
enum class HLIconButtonSize {
    /** The symbol in the title-3 face: a button of its own. */
    standard,

    /** The symbol at the size of the text beside it. */
    `inline`,
}

object HLIconButton {
    /** What a style and a state come to on the screen. */
    data class Appearance(
        val surface: Surface,
        val ink: Ink,
        /** Whether the symbol is drawn in its filled variant. */
        val filledSymbol: Boolean,
    ) {
        enum class Surface {
            none,

            /** The glass circle of a bar. */
            glass,

            /** The surface of a chosen chip. */
            selected,
        }

        enum class Ink {
            /** The quiet ink of a button at rest. */
            resting,

            /** The full ink, for "on" without a surface. */
            full,

            /** The ink of a chosen chip, on its surface. */
            onSelectedSurface,
        }
    }

    /**
     * The one place that decides how style and state are drawn. Inside the
     * action group of a tab header the group is the glass, so a bar button at
     * rest draws no circle of its own.
     */
    fun appearance(style: HLIconButtonStyle, isSelected: Boolean, inGroup: Boolean = false): Appearance = when {
        inGroup && style == HLIconButtonStyle.bar && !isSelected -> Appearance(Appearance.Surface.none, Appearance.Ink.resting, false)
        style == HLIconButtonStyle.plain ->
            if (isSelected) Appearance(Appearance.Surface.none, Appearance.Ink.full, true) else Appearance(Appearance.Surface.none, Appearance.Ink.resting, false)
        isSelected -> Appearance(Appearance.Surface.selected, Appearance.Ink.onSelectedSurface, true)
        else -> Appearance(Appearance.Surface.glass, Appearance.Ink.resting, false)
    }

    /** Side length at the standard text size, visible circle and tap area. */
    val baseSide: Dp = HLLayout.iconButton

    /** Largest side length the button grows to with the text size. */
    val maxSide: Dp = 64.dp

    fun symbolFont(size: HLIconButtonSize): Font = if (size == HLIconButtonSize.standard) Font.hlTitle3 else Font.hlBody

    /** Never below the tap target, never so large that two buttons crowd a title out of its line. */
    fun side(forScaled: Dp): Dp = forScaled.coerceIn(baseSide, maxSide)
}

/**
 * A button that is only a symbol, with a spoken [label]. A button that stands
 * for a state says so with [isSelected]: "on" is dark, as on a chosen chip, and
 * the symbol is drawn in its filled variant.
 */
@Composable
fun HLIconButton(
    systemImage: String,
    label: String,
    modifier: Modifier = Modifier,
    style: HLIconButtonStyle = HLIconButtonStyle.plain,
    isSelected: Boolean = false,
    size: HLIconButtonSize = HLIconButtonSize.standard,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    action: () -> Unit,
) = Button(
    action,
    modifier.spoken(label, isSelected),
    // A running button keeps its place and takes no second tap.
    enabled && !isLoading,
) { Symbol(systemImage, style, isSelected, size, isLoading) }

/** The symbol as the handle of a menu. Swift: `HLIconButton(systemImage:label:menu:)`. */
@Composable
fun HLIconMenuButton(
    systemImage: String,
    label: String,
    menu: MenuContent.() -> Unit,
    modifier: Modifier = Modifier,
    style: HLIconButtonStyle = HLIconButtonStyle.plain,
    isSelected: Boolean = false,
) = Menu(menu, modifier.spoken(label, isSelected)) { Symbol(systemImage, style, isSelected, HLIconButtonSize.standard, isLoading = false) }

internal fun Modifier.spoken(label: String, isSelected: Boolean): Modifier = semantics {
    contentDescription = label
    if (isSelected) selected = true
}

@Composable
private fun Symbol(systemImage: String, style: HLIconButtonStyle, isSelected: Boolean, size: HLIconButtonSize, isLoading: Boolean) {
    val side = if (size == HLIconButtonSize.standard) HLIconButton.side(scaledMetric(HLLayout.iconButton, relativeTo = Font.TextStyle.title3)) else HLHitTarget.minimum
    val appearance = HLIconButton.appearance(style, isSelected, LocalHlInHeaderActionGroup.current)
    val ink = color(appearance.ink)
    val surface = when (appearance.surface) {
        HLIconButton.Appearance.Surface.none -> Modifier
        HLIconButton.Appearance.Surface.glass -> Modifier.hlGlassEffect(fallback = HLColor.backgroundEleva)
        HLIconButton.Appearance.Surface.selected -> Modifier.background(HLSelectedSurface.fill, Circle)
    }
    Box(surface.size(side), contentAlignment = Alignment.Center) {
        if (isLoading) {
            ProgressView(controlSize = HLInlineProgress.controlSize, tint = ink)
        } else {
            Image(systemImage, font = HLIconButton.symbolFont(size), foregroundStyle = ink, filled = appearance.filledSymbol)
        }
    }
}

private fun color(ink: HLIconButton.Appearance.Ink): Color = when (ink) {
    HLIconButton.Appearance.Ink.resting -> HLText.secondary
    HLIconButton.Appearance.Ink.full -> HLText.primary
    HLIconButton.Appearance.Ink.onSelectedSurface -> HLSelectedSurface.ink
}

object HLDismissButton {
    const val systemImage = "xmark"
}

/** The close of a card that can be put away: the cross alone, 44 pt, spoken as "Close" unless the card names what goes. */
@Composable
fun HLDismissButton(modifier: Modifier = Modifier, label: String = HLControlWord.close.text, action: () -> Unit) =
    HLIconButton(HLDismissButton.systemImage, label, modifier, action = action)
