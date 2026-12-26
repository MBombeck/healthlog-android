package dev.healthlog.android.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

enum class ColorScheme { light, dark }

/**
 * Light or dark, for the whole app. A SwiftUI `Color("Background")` finds its
 * value when it is drawn; here every colour token asks this state when it is
 * read, so `HLColor.background` works in a composable, in a draw block and in
 * a plain function alike, and all of them follow when the setting changes.
 * Keep a colour in a `val` with a getter, never in a stored one.
 */
object HLAppearance {
    var colorScheme by mutableStateOf(ColorScheme.light)
        internal set

    /** "Increase Contrast" of iOS, the contrast above the standard one in the settings of Android 14 and later. */
    var increasesContrast by mutableStateOf(false)
        internal set
}

/** A colour set of the asset catalogue. */
internal class HLColorAsset(
    private val light: Color,
    private val dark: Color,
    private val lightContrast: Color = light,
    private val darkContrast: Color = dark,
) {
    val color: Color get() = resolve(HLAppearance.colorScheme)

    fun resolve(scheme: ColorScheme): Color = when (scheme) {
        ColorScheme.light -> if (HLAppearance.increasesContrast) lightContrast else light
        ColorScheme.dark -> if (HLAppearance.increasesContrast) darkContrast else dark
    }
}

/** `Color(hex:)` */
fun Color(hex: Int, alpha: Double = 1.0): Color =
    Color(red = hex shr 16 and 0xFF, green = hex shr 8 and 0xFF, blue = hex and 0xFF, alpha = (alpha * 255 + 0.5).toInt())

/** `Color.opacity(_:)` makes a colour more transparent, it does not set the value. */
fun Color.opacity(opacity: Float): Color = copy(alpha = alpha * opacity)

fun Color.opacity(opacity: Double): Color = opacity(opacity.toFloat())

/** Blends towards [other] in sRGB, channel by channel. */
fun Color.blended(with: Color, fraction: Double): Color {
    val t = fraction.coerceIn(0.0, 1.0).toFloat()
    return Color(
        red = red + (with.red - red) * t,
        green = green + (with.green - green) * t,
        blue = blue + (with.blue - blue) * t,
        alpha = alpha + (with.alpha - alpha) * t,
    )
}

/** Colours iOS brings itself, with the values it documents. */
object SystemColor {
    val label: Color get() = scheme(0x000000, 1.0, 0xFFFFFF, 1.0)
    val secondaryLabel: Color get() = scheme(0x3C3C43, 0.6, 0xEBEBF5, 0.6)
    val tertiaryLabel: Color get() = scheme(0x3C3C43, 0.3, 0xEBEBF5, 0.3)
    val placeholderText: Color get() = scheme(0x3C3C43, 0.3, 0xEBEBF5, 0.3)
    val separator: Color get() = scheme(0x3C3C43, 0.29, 0x545458, 0.6)
    val systemBackground: Color get() = scheme(0xFFFFFF, 1.0, 0x000000, 1.0)
    val secondarySystemBackground: Color get() = scheme(0xF2F2F7, 1.0, 0x1C1C1E, 1.0)
    val secondarySystemFill: Color get() = scheme(0x787880, 0.16, 0x787880, 0.32)
    val tertiarySystemFill: Color get() = scheme(0x767680, 0.12, 0x767680, 0.24)
    val systemGray4: Color get() = scheme(0xD1D1D6, 1.0, 0x3A3A3C, 1.0)
    val systemRed: Color get() = scheme(0xFF383C, 1.0, 0xFF4245, 1.0)
    val systemGreen: Color get() = scheme(0x34C759, 1.0, 0x30D158, 1.0)

    private fun scheme(light: Int, lightAlpha: Double, dark: Int, darkAlpha: Double): Color =
        if (HLAppearance.colorScheme == ColorScheme.dark) Color(hex = dark, alpha = darkAlpha) else Color(hex = light, alpha = lightAlpha)
}

/** The light tone in either appearance, for a picture that leaves the app: `ImageRenderer` draws one in the light appearance. */
val HLText.primaryOnExport: Color get() = HLColorAssets.TextPrimaryMono.resolve(ColorScheme.light)
