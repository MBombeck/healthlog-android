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
    fun `the value grows with the text until the inner diameter caps it, and the longest one still fits`() {
        val stroke = HLRing.derivedStroke(92.dp)
        val inner = HLRing.innerDiameter(92.dp, stroke)
        val (standard, larger, largest) = listOf(0.22f, 0.30f, 0.456f).map { HLRing.valueFontSize(92.dp, stroke, it) }
        assertEquals(20.24f, standard.value, 0.01f)
        assertTrue(larger > standard)
        assertEquals((inner * HLRing.valueFontCap).value, largest.value, 0.001f)
        assertTrue("five digits at the floor", largest * (5 * 0.55f * HLRing.valueMinimumScale) < inner)
    }
}
