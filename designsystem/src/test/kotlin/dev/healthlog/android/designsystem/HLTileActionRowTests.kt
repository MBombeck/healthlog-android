package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class HLTileActionRowTests {
    private fun arrangement(vararg idealWidths: Int, available: Int?) = HLTileActionRow.arrangement(idealWidths.toList(), spacing = 8, available = available)

    @Test
    fun `both labels fit their half, the row stays`() = assertEquals(HLTileActionRow.Arrangement.row, arrangement(135, 155, available = 370))

    @Test
    fun `fits by sum, not by half, stacks`() = assertEquals(HLTileActionRow.Arrangement.column, arrangement(135, 155, available = 311))

    @Test
    fun `accessibility sizes stack`() = assertEquals(HLTileActionRow.Arrangement.column, arrangement(260, 330, available = 370))

    @Test
    fun `an ideal size query and a single button are always a row`() {
        assertEquals(HLTileActionRow.Arrangement.row, arrangement(135, 155, available = null))
        assertEquals(HLTileActionRow.Arrangement.row, arrangement(400, available = 300))
    }

    @Test
    fun `without a limit the row takes the whole width, as on the phone`() {
        assertEquals(listOf(376, 376), listOf(1, 2).map { HLTileActionRow.rowWidth(376, it, spacing = 8, maximumItemWidth = null) })
        assertEquals(376, HLTileActionRow.columnWidth(376, null))
    }

    @Test
    fun `with a limit no action is wider than it, and a narrow card is still filled`() {
        assertEquals(listOf(320, 648, 300), listOf(648 to 1, 992 to 2, 300 to 2).map { (width, count) -> HLTileActionRow.rowWidth(width, count, 8, 320) })
        assertEquals(listOf(320, 300), listOf(648, 300).map { HLTileActionRow.columnWidth(it, 320) })
    }
}
