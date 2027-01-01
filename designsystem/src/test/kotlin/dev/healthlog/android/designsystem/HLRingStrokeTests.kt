package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLRingStrokeTests {
    @Test
    fun `the stroke is 8,5 percent of the side, never under six`() {
        val expected = mapOf(32 to 6f, 60 to 6f, 70 to 6f, 72 to 6.12f, 92 to 7.82f, 140 to 11.9f)
        for ((side, stroke) in expected) assertEquals("$side", stroke, HLRing.derivedStroke(side.dp).value, 0.01f)
    }

    @Test
    fun `the value grows with the ring until the inner diameter caps it, and the longest one still fits`() {
        for (side in listOf(60.dp, 92.dp, 140.dp, 200.dp)) {
            val stroke = HLRing.derivedStroke(side)
            val inner = HLRing.innerDiameter(side, stroke)
            val size = HLRing.valueFontSize(side, stroke)
            assertEquals("$side", minOf(side / 3, inner * 0.42f).value, size.value, 0.001f)
            assertTrue("a ring of $side sets its value in $size", size > side * 0.3f)
            if (side == 92.dp) assertTrue("five digits at the floor", size * (5 * 0.55f * HLRing.valueMinimumScale) < inner)
        }
    }
}
