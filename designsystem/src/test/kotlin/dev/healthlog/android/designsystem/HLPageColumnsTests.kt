package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HLPageColumnsTests {
    private fun sideBySide(width: Dp) =
        HLPageColumns.sideBySide.arrangement(width) == HLPageColumns.Arrangement.sideBySide

    @Test
    fun `a page of tiles goes side by side from a tablet on`() = assertEquals(
        listOf(false, false, false, false, false, false, true, true, true, true),
        AdaptiveWidths.all.map { sideBySide(AdaptiveWidths.content(it)) },
    )

    @Test
    fun `a single column page and a readable page always stack`() {
        for (window in AdaptiveWidths.all) {
            assertEquals(HLPageColumns.Arrangement.stacked, HLPageColumns.single.arrangement(AdaptiveWidths.content(window)))
            assertEquals(false, sideBySide(HLPageMargins.contentWidth(window)))
        }
    }

    @Test
    fun `the switch lies exactly at the minimum`() {
        assertEquals(false, sideBySide(HLLayout.sideBySideMinimum - 1.dp))
        assertEquals(true, sideBySide(HLLayout.sideBySideMinimum))
        assertEquals(360.dp, HLPageColumns.columnWidth(HLLayout.sideBySideMinimum))
    }
}
