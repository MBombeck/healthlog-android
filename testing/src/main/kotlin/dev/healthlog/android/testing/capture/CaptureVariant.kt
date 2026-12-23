package dev.healthlog.android.testing.capture

import androidx.compose.ui.unit.IntSize
import java.util.Locale

/**
 * The four variants every screen is captured in, at the width of the phone the
 * iOS captures come from: 402 x 874 points at three pixels per point. One dp
 * here is one point there, so frames can be compared as they are.
 */
enum class CaptureVariant(val language: String, val region: String, val dark: Boolean, val fontScale: Float) {
    germanLight("de", "DE", dark = false, fontScale = 1f),
    englishDark("en", "US", dark = true, fontScale = 1f),
    koreanLight("ko", "KR", dark = false, fontScale = 1f),

    /**
     * The largest size Android offers. Body text of 17 is 29 there, which is
     * iOS at accessibility1 (28), not at its largest size (53): that is the iOS
     * capture to lay beside it.
     */
    germanLargestFont("de", "DE", dark = false, fontScale = 2f),
    ;

    val locale: Locale get() = Locale.Builder().setLanguage(language).setRegion(region).build()

    internal fun qualifiers(size: IntSize): String =
        "$language-r$region-w${size.width}dp-h${size.height}dp-${if (dark) "night" else "notnight"}-xxhdpi"

    companion object {
        const val WIDTH = 402
        const val HEIGHT = 874

        /** Status bar and home indicator of that phone. */
        const val TOP_INSET = 62
        const val BOTTOM_INSET = 34
    }
}
