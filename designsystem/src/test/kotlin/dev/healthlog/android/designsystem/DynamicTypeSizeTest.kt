package dev.healthlog.android.designsystem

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
}
