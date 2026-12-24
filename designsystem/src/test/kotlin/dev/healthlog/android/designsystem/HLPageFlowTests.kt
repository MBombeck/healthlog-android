package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLPageColumnSide.leading
import dev.healthlog.android.designsystem.HLPageColumnSide.trailing
import dev.healthlog.android.designsystem.HLPageFlowLayout.Block
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HLPageFlowTests {
    private val blocks = listOf(Block(leading, 100f), Block(trailing, 40f), Block(leading, 0f), Block(trailing, 60f), Block(leading, 30f))

    @Test
    fun `stacked in the given order, a card gap between two, nothing for an empty block`() =
        assertEquals(listOf(0f, 116f, 172f, 172f, 248f) to 278f, HLPageFlowLayout.positions(blocks, isPair = false))

    @Test
    fun `side by side each column keeps its own order and starts at the top`() =
        assertEquals(listOf(0f, 0f, 116f, 56f, 116f) to 146f, HLPageFlowLayout.positions(blocks, isPair = true))

    @Test
    fun `two columns from two modules on`() {
        for (width in ModuleWidths.all) {
            assertEquals("$width", width >= 616.dp, HLPageFlowLayout.isPair(blocks, width))
            assertFalse(HLPageFlowLayout.isPair(blocks, width, DynamicTypeSize.accessibility3))
        }
    }

    @Test
    fun `an empty column, or a heading alone beside a full one, leaves the blocks in one`() {
        assertFalse(HLPageFlowLayout.isPair(listOf(Block(leading, 100f), Block(trailing, 0f)), 1000.dp))
        assertFalse(HLPageFlowLayout.isPair(emptyList(), 1000.dp))
        assertFalse(HLPageFlowLayout.isPair(listOf(Block(leading, 60f), Block(trailing, 320f)), 1000.dp))
        assertTrue(HLPageFlowLayout.isPair(listOf(Block(leading, 80f), Block(trailing, 320f)), 1000.dp))
    }
}
// InsightsOverviewColumnsTests: with the overview of Insights
