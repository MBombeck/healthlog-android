package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicTypeSizeTest {
    @Test
    fun `the scales Android offers land on a step`() {
        assertEquals(DynamicTypeSize.xSmall, DynamicTypeSize.of(0.85f))
        assertEquals(DynamicTypeSize.large, DynamicTypeSize.of(1f))
        assertEquals(DynamicTypeSize.xLarge, DynamicTypeSize.of(1.15f))
        assertFalse(DynamicTypeSize.of(1.3f).isAccessibilitySize)
        assertEquals(DynamicTypeSize.accessibility1, DynamicTypeSize.of(1.5f))
        assertTrue(DynamicTypeSize.of(1.8f).isAccessibilitySize)
        assertEquals(DynamicTypeSize.accessibility2, DynamicTypeSize.of(2f))
    }
}
