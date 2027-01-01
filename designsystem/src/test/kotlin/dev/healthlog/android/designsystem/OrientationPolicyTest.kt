package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationPolicyTest {
    @Test
    fun onlyAnOpenFoldableIsKnownByItsScreen() {
        val screens = mapOf(
            "a foldable, open" to Triple(2208, 1840, 420),
            "the same one, closed" to Triple(1080, 2092, 420),
            "a narrower foldable, open" to Triple(1856, 2160, 420),
            "a phone" to Triple(1080, 2400, 420),
            "a phone below its own resolution, everything small" to Triple(1440, 3088, 375),
            "the small screen of a flip phone" to Triple(1048, 948, 340),
        )
        assertEquals(
            listOf("a foldable, open", "a narrower foldable, open"),
            screens.filterValues { (width, height, density) -> OrientationPolicy.isOpenFoldable(width, height, density) }.keys.toList(),
        )
    }
}
