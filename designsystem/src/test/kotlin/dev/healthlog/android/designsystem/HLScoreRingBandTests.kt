package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HLScoreRingBandTests {
    private fun line(width: Dp, count: Int, narrowest: Dp = 0.dp) = HLScoreRingBandLayout.arrangement(width, count, narrowest = narrowest)

    @Test
    fun `up to three rings stand still and share the line at every width`() {
        for (width in ModuleWidths.all) for (count in 1..HLScoreRingBandLayout.standardCount) {
            val line = line(width, count)
            assertFalse(line.scrolls)
            assertEquals(count, line.inView)
            assertTrue(line.tileWidth <= HLLayout.tileMaxWidth)
            assertTrue("never past the band", line.tileWidth * count + HLSpace.sm * (count - 1) <= width + 0.001.dp)
        }
    }

    @Test
    fun `from a fourth ring one still line where each has the minimum, else a swipe with three or more in view`() {
        for (width in ModuleWidths.all) for (count in 4..8) {
            val line = line(width, count)
            val at = "$width x $count"
            assertEquals(at, (width - HLSpace.sm * (count - 1)) / count < HLTileRole.ring.minimumWidth, line.scrolls)
            assertTrue(at, line.tileWidth <= HLLayout.tileMaxWidth)
            if (line.scrolls) {
                assertTrue(at, line.inView in HLScoreRingBandLayout.standardCount until count)
                val shown = width + HLLayout.pageMargin - (line.tileWidth + HLSpace.sm) * line.inView
                assertTrue("a part of the next tile shows at the edge: $at", shown > 0.dp && shown < line.tileWidth)
            } else {
                assertEquals(at, count, line.inView)
                assertTrue(at, line.tileWidth >= HLTileRole.ring.minimumWidth - 0.001.dp)
            }
        }
    }

    @Test
    fun `a tile stops at the cap of the ring role`() {
        assertEquals(HLLayout.tileMaxWidth, line(1248.dp, 3).tileWidth)
        assertEquals(HLLayout.tileMaxWidth, line(1770.dp, 4).tileWidth)
        assertFalse(line(1024.dp, 5).scrolls)
        assertEquals((1024 - 32) / 5f, line(1024.dp, 5).tileWidth.value, 0.001f)
    }

    @Test
    fun `on the phone three share the line, four and more scroll with three in view`() {
        assertFalse(line(408.dp, 3).scrolls)
        assertEquals((408 - 16) / 3f, line(408.dp, 3).tileWidth.value, 0.001f)
        for (count in 4..6) {
            assertEquals(true to 3, line(408.dp, count).scrolls to line(408.dp, count).inView)
            assertEquals(HLScoreRingBandLayout.scrollPlace(408.dp, 3), line(408.dp, count).tileWidth)
        }
    }

    @Test
    fun `no place is narrower than its ring, and nothing divides by nothing`() {
        assertTrue(line(256.dp, 5, narrowest = 84.dp).scrolls)
        assertTrue(line(256.dp, 5, narrowest = 84.dp).tileWidth >= 84.dp)
        assertEquals(HLScoreRingBandLayout.Arrangement(HLTileRole.ring.minimumWidth, scrolls = false, inView = 3), line(0.dp, 3))
        assertEquals(true to 3, line(0.dp, 5).scrolls to line(0.dp, 5).inView)
        assertEquals(0, line(400.dp, 0).inView)
    }
}
