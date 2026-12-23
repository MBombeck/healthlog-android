package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** Keeps a tinted foreground readable: WCAG 2.1, 4.5:1 for text and 3:1 for parts of a control. */
object HLContrastClamp {
    const val wcagAATextRatio = 4.5
    const val wcagAAUIRatio = 3.0

    enum class Surface { canvas, card }

    /** [candidate] if it reaches the text ratio on [against] in [scheme], else the text ink. */
    fun clampedAccent(candidate: Color, against: Surface, scheme: ColorScheme): Color {
        val background = when (against) {
            Surface.canvas -> HLColorAssets.SurfacePrimary.resolve(scheme)
            Surface.card -> HLColorAssets.SurfaceSecondary.resolve(scheme)
        }
        return if (contrastRatio(candidate, background) >= wcagAATextRatio) candidate else HLText.primary
    }

    /** From 1 (the same colour) to 21 (black on white). Transparency is left out, as on iOS. */
    fun contrastRatio(foreground: Color, background: Color): Double {
        val front = relativeLuminance(foreground)
        val back = relativeLuminance(background)
        return (maxOf(front, back) + 0.05) / (minOf(front, back) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}

/** This accent, or the text ink where it would be hard to read on the page. */
fun Color.clampedForCanvas(scheme: ColorScheme): Color = HLContrastClamp.clampedAccent(this, HLContrastClamp.Surface.canvas, scheme)
