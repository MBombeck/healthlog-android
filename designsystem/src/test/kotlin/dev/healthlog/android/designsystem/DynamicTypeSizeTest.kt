package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicTypeSizeTest {
    @Test
    fun `the step follows the size of the text`() {
        assertEquals(DynamicTypeSize.xSmall, DynamicTypeSize.of(17 * 0.85f))
        assertEquals(DynamicTypeSize.large, DynamicTypeSize.of(17f))
        assertEquals(DynamicTypeSize.xLarge, DynamicTypeSize.of(17 * 1.15f))
        assertFalse(DynamicTypeSize.of(17 * 1.3f).isAccessibilitySize)
        // 150 % and 200 % on Android's curve, then 200 % without one.
        assertEquals(DynamicTypeSize.xxxLarge, DynamicTypeSize.of(23.5f))
        assertEquals(DynamicTypeSize.accessibility1, DynamicTypeSize.of(29f))
        assertEquals(DynamicTypeSize.accessibility2, DynamicTypeSize.of(34f))
        assertTrue(DynamicTypeSize.accessibility1.isAccessibilitySize)
    }

    /** They stayed as small as at the default size, however large the person had set the text. */
    @Test
    fun `a word in a bar grows as far as the bar has room, and is never cut earlier for it`() {
        assertEquals(17.dp, DynamicTypeSize.large.inBar(17.dp))
        assertEquals("small text makes no bar smaller", 17.dp, DynamicTypeSize.xSmall.inBar(17.dp))
        assertEquals(19.dp.value, DynamicTypeSize.xLarge.inBar(17.dp).value, 0.01f)
        for (size in DynamicTypeSize.entries) {
            assertTrue("$size", size.inBar(17.dp) <= 23.dp)
            assertEquals("$size, shrunk", 17f, size.inBar(17.dp).value * size.minimumScaleInBar, 0.01f)
        }
        assertTrue(DynamicTypeSize.accessibility1.inBar(17.dp) > 22.dp)
    }
}
