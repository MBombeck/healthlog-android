package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLAdaptiveGridTests {
    private val phoneMinimum = 132.dp
    private val widths = AdaptiveWidths.all.map(AdaptiveWidths::content)

    private fun columns(width: Dp, minimum: Dp, maximum: Int, even: Boolean = false) =
        HLAdaptiveGrid.columns(width, minimum, maximum, spacing = HLLayout.tileGap, even = even)

    @Test
    fun `large tiles, one column on the phone, up to three on a tablet`() =
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 3, 3, 3, 3), widths.map { columns(it, 240.dp, 3) })

    @Test
    fun `the phone's two columns stay two at every width`() = widths.forEach { assertEquals("$it", 2, columns(it, phoneMinimum, 2)) }

    @Test
    fun `on 440 the phone's tiles fill the row with the card gap between them`() {
        val width = AdaptiveWidths.content(440.dp)
        assertEquals(196.dp, HLAdaptiveGrid.tileWidth(width, columns = 2))
        assertEquals(width, HLAdaptiveGrid.rowWidth(width, columns = 2))
    }

    @Test
    fun `without the gaps the rule is width by minimum, capped and at least one`() {
        fun plain(width: Int, maximum: Int = 3) = HLAdaptiveGrid.columns(width.dp, 240.dp, maximum)
        assertEquals(listOf(3, 2, 3, 1, 1), listOf(720, 719, 2000, 100, 0).map { plain(it) })
        assertEquals(1, plain(720, maximum = 1))
    }

    @Test
    fun `with the gaps no tile falls under the minimum, none grows over the maximum`() {
        for (width in widths) {
            for (minimum in listOf(phoneMinimum, 160.dp, 240.dp)) {
                val columns = columns(width, minimum, 4)
                if (columns > 1) assertTrue("$width $minimum", (width - HLLayout.tileGap * (columns - 1)) / columns >= minimum)
            }
            val columns = columns(width, 240.dp, 3)
            val tile = HLAdaptiveGrid.tileWidth(width, columns)
            if (columns > 1) assertTrue(tile <= HLLayout.tileMaxWidth) else assertEquals("one column fills", width, tile)
            assertTrue(HLAdaptiveGrid.rowWidth(width, columns) <= width + 0.001.dp)
            assertEquals("without a cap the row fills its width", width.value, HLAdaptiveGrid.rowWidth(width, columns, maximum = null).value, 0.001f)
        }
    }

    @Test
    fun `even columns, an odd count drops by one, one column stays one`() {
        val open = AdaptiveWidths.content(1032.dp)
        assertEquals(2, columns(open, 240.dp, 3, even = true))
        assertEquals(4, columns(open, 160.dp, 4, even = true))
        assertEquals(1, columns(300.dp, 240.dp, 3, even = true))
    }

    @Test
    fun `the statistic row breaks only where its cells would squeeze`() {
        assertEquals(4, HLStatGrid.columns(4, DynamicTypeSize.large, null))
        assertEquals(4, HLStatGrid.columns(4, DynamicTypeSize.large, 256.dp))
        assertEquals(4, HLStatGrid.columns(4, DynamicTypeSize.large, 376.dp))
        assertEquals(2, HLStatGrid.columns(4, DynamicTypeSize.large, 150.dp))
        assertEquals(2, HLStatGrid.columns(4, DynamicTypeSize.accessibility2, 1000.dp))
        assertEquals(1, HLStatGrid.columns(1, DynamicTypeSize.large, 40.dp))
    }
}
