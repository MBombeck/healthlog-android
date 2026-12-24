package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLContrastClampTests {
    @After
    fun light() {
        HLAppearance.colorScheme = ColorScheme.light
    }

    private fun ratioAgainstCanvas(scheme: ColorScheme, candidate: () -> Color): Double {
        HLAppearance.colorScheme = scheme
        return HLContrastClamp.contrastRatio(candidate(), HLSurface.primary)
    }

    private fun clampedRatio(scheme: ColorScheme, candidate: () -> Color): Double =
        ratioAgainstCanvas(scheme) { HLContrastClamp.clampedAccent(candidate(), HLContrastClamp.Surface.canvas, scheme) }

    @Test
    fun `cyan fails on the light canvas, the clamp makes it readable`() {
        assertTrue(ratioAgainstCanvas(ColorScheme.light) { HLColor.cyan } < HLContrastClamp.wcagAATextRatio)
        assertTrue(clampedRatio(ColorScheme.light) { HLColor.cyan } >= HLContrastClamp.wcagAATextRatio)
    }

    @Test
    fun `a colour that passes goes through unchanged`() {
        val before = ratioAgainstCanvas(ColorScheme.dark) { HLText.primary }
        assertTrue(before >= HLContrastClamp.wcagAATextRatio)
        assertTrue(abs(clampedRatio(ColorScheme.dark) { HLText.primary } - before) < 0.01)
    }

    @Test
    fun `the ratio at its two ends`() {
        assertEquals(21.0, HLContrastClamp.contrastRatio(Color.Black, Color.White), 0.1)
        assertEquals(1.0, HLContrastClamp.contrastRatio(Color.White, Color.White), 0.01)
        assertEquals(4.5, HLContrastClamp.wcagAATextRatio, 0.0)
        assertEquals(3.0, HLContrastClamp.wcagAAUIRatio, 0.0)
    }

    /** The banners write white on the colour of a failure, and their button lies on top of it. */
    @Test
    fun `white words are readable on a banner in both appearances`() {
        for (scheme in ColorScheme.entries) {
            HLAppearance.colorScheme = scheme
            val fill = HLColor.statusBadFill
            assertTrue("$scheme", HLContrastClamp.contrastRatio(Color.White, fill) >= HLContrastClamp.wcagAATextRatio)
            val button = BannerRetryFill.compositeOver(fill)
            assertTrue("button on $scheme", HLContrastClamp.contrastRatio(Color.White, button) >= HLContrastClamp.wcagAATextRatio)
        }
    }

    @Test
    fun `the result never drops below AA`() {
        val candidates = mapOf<String, () -> Color>(
            "cyan" to { HLColor.cyan }, "orange" to { HLColor.orange }, "green" to { HLColor.green }, "blue" to { Color(hex = 0x0088FF) },
            "label" to { SystemColor.label }, "secondaryLabel" to { SystemColor.secondaryLabel }, "primary" to { HLText.primary },
        )
        for ((name, color) in candidates) {
            for (scheme in ColorScheme.entries) {
                val ratio = clampedRatio(scheme, color)
                assertTrue("$name on $scheme: $ratio", ratio >= HLContrastClamp.wcagAATextRatio)
            }
        }
    }
}
