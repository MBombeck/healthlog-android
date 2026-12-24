package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HLAdaptiveGridRuleTests {
    /** A grid as a screen builds it. */
    private class Grid(val minimum: Dp, val maximum: Int, val even: Boolean = false, val cap: Dp? = HLLayout.tileMaxWidth, val avoidsLoneTile: Boolean = false) {
        constructor(role: HLTileRole, even: Boolean = false) : this(role.minimumWidth, role.maximumColumns, even, role.maximumTileWidth, avoidsLoneTile = true)

        fun columns(width: Dp) = HLAdaptiveGrid.columns(width, minimum, maximum, HLLayout.tileGap, even)
        fun columns(width: Dp, count: Int) =
            HLAdaptiveGrid.columns(width, count, minimum, maximum, even = even, sharesRow = cap == null, avoidsLoneTile = avoidsLoneTile)
    }

    @Test
    fun `the roles, one minimum and one most columns each`() {
        assertEquals(listOf(176.dp, 128.dp, 300.dp, 300.dp), HLTileRole.entries.map { it.minimumWidth })
        assertEquals(listOf(6, 5, 3, 3), HLTileRole.entries.map { it.maximumColumns })
        assertEquals(listOf(null, HLLayout.tileMaxWidth, null, null), HLTileRole.entries.map { it.maximumTileWidth })
    }

    @Test
    fun `at every width and count the rule holds its promises`() {
        for (width in ModuleWidths.all) for (role in HLTileRole.entries) for (even in listOf(false, true)) {
            val grid = Grid(role, even)
            val base = grid.columns(width)
            for (count in 1..13) {
                val columns = grid.columns(width, count)
                val at = "$width $role $count even $even"
                assertTrue(at, columns in 1..role.maximumColumns)
                assertTrue("more than the even count only to put every tile in one row: $at", columns <= base || even && columns == count)
                if (columns > 1) assertTrue(at, HLAdaptiveGrid.tileWidth(width, columns, maximum = role.maximumTileWidth) >= role.minimumWidth - 0.001.dp)
                if (columns < base) assertTrue(at, columns == count || columns == base - 1)
                if (even && width < HLAdaptiveGrid.oddRowMinimumWidth && columns > 1) assertEquals(at, 0, columns % 2)
            }
        }
    }

    @Test
    fun `few tiles share a filled row, capped tiles keep their columns`() {
        assertEquals(listOf(2, 1), listOf(2, 1).map { Grid(HLTileRole.metric).columns(1024.dp, it) })
        assertEquals(4, Grid(128.dp, 4, even = true, avoidsLoneTile = true).columns(720.dp, 3))
    }

    @Test
    fun `a lone last tile, one row where all fit, else one column fewer where that closes it`() {
        val today = Grid(236.dp, 4, cap = null, avoidsLoneTile = true)
        assertEquals(listOf(3, 3, 4), listOf(5, 9, 13).map { today.columns(1000.dp, it) })
        val six = Grid(100.dp, 6, cap = null, avoidsLoneTile = true)
        assertEquals("never two columns fewer", listOf(5, 5, 6), listOf(13, 7, 31).map { six.columns(700.dp, it) })
        assertEquals("without the option the count stays", 4, Grid(236.dp, 4, cap = null).columns(1000.dp, 5))
    }

    @Test
    fun `a last row two places short, one column fewer where that fills it more and leaves none alone`() {
        fun closing(base: Int, count: Int, oddAllowed: Boolean = true) = HLAdaptiveGrid.closingColumns(base, count, fitting = base, oddAllowed)
        assertEquals(listOf(4, 4, 3), listOf(closing(5, 8), closing(5, 7), closing(4, 6)))
        assertEquals(4, closing(4, 6, oddAllowed = false))
        assertEquals("one empty place stays", listOf(3, 4), listOf(closing(3, 5), closing(4, 7)))
        assertEquals("three would leave one alone", 4, closing(4, 10))
        assertEquals("filled rows and a single row stay", listOf(4, 4), listOf(closing(4, 8), closing(4, 3)))
        assertEquals("two never drop to one", 2, closing(2, 3))
        assertEquals(listOf(2, 0), listOf(HLAdaptiveGrid.emptyPlaces(8, 5), HLAdaptiveGrid.emptyPlaces(3, 5)))
        assertFalse(HLAdaptiveGrid.leavesGap(7, 4))
        assertTrue(HLAdaptiveGrid.leavesGap(6, 4))
    }

    @Test
    fun `the closing rule at the width list`() {
        val grid = Grid(HLTileRole.metric)
        for (width in ModuleWidths.all) {
            val base = grid.columns(width)
            for (count in base + 1..base * 3 + 1) {
                val columns = grid.columns(width, count)
                assertTrue(columns == base || columns == base - 1)
                if (columns == base - 1) {
                    assertTrue(HLAdaptiveGrid.emptyPlaces(count, columns) < HLAdaptiveGrid.emptyPlaces(count, base))
                    assertFalse(HLAdaptiveGrid.leavesLoneTile(count, columns))
                }
            }
        }
    }

    @Test
    fun `an even grid keeps even columns over a fold, odd rows only from 700`() {
        val ring = Grid(128.dp, 5, even = true, avoidsLoneTile = true)
        assertEquals(listOf(4, 5, 2), listOf(637.dp, 712.dp, 370.dp).map { ring.columns(it, 5) })
        for (count in 2..7) assertEquals("the phone", 2, ring.columns(408.dp, count))
        assertEquals(196.dp, HLAdaptiveGrid.tileWidth(408.dp, 2))
    }

    @Test
    fun `the role grid caps its columns at the accessibility sizes`() {
        assertEquals(listOf(2, 1), listOf(DynamicTypeSize.accessibility1, DynamicTypeSize.accessibility3).map { HLAdaptiveGrid.maximumColumns(6, it) })
    }
}
// DashboardTileRow, TodayLayout, TodayMorningPresentation: the grids of the start page, tested with it
