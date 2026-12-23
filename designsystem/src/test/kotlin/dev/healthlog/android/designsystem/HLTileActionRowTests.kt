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
}
