package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.DashboardTileRow.Shape
import dev.healthlog.android.screens.dashboard.tiles.SleepCompositeTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One row of tiles. What a save of the layout sends stands with the layout itself. */
class TileRowTests : RuleTest() {
    private fun row(window: Int): Dp = HLPage.contentWidth(window.dp, HLPageWidth.surface)
    private fun capacity(window: Int): Int = DashboardTileRow.capacity(row(window), DynamicTypeSize.large)

    @Test
    fun `closed, the row follows the rule of the server, at most six`() {
        val server = mapOf(320 to 2, 440 to 2, 466 to 2, 540 to 2, 669 to 3, 744 to 3, 834 to 4, 1032 to 5, 1133 to 5, 1376 to 6)
        assertEquals(server, server.mapValues { DashboardTileRow.serverColumns(row(it.key)) })
        assertEquals(listOf(2, 2, 2, 2, 2, 2, 3, 6, 6), listOf(390, 320, 583, 584, 669, 731, 732, 1440, 2000).map(::capacity))
        assertEquals(listOf(2, 2, 3), listOf(363, 551, 552).map { DashboardTileRow.serverColumns(it.dp) })
    }

    @Test
    fun `fewer tiles share the width`() {
        assertEquals(3, DashboardTileRow.rowColumns(capacity = 6, count = 3))
        assertEquals(2, DashboardTileRow.rowColumns(capacity = 2, count = 7))
        assertEquals(1, DashboardTileRow.rowColumns(capacity = 2, count = 0))
        assertEquals(12.dp, DashboardTileRow.ruleGap)
    }

    @Test
    fun `the row shrinks with the largest text sizes, and unmeasured it is the phone's`() {
        assertEquals(2, DashboardTileRow.capacity(row(1376), DynamicTypeSize.accessibility1))
        assertEquals(1, DashboardTileRow.capacity(row(1376), DynamicTypeSize.accessibility3))
        assertEquals(1, DashboardTileRow.capacity(390.dp, DynamicTypeSize.accessibility5))
        assertEquals(2, DashboardTileRow.capacity(null, DynamicTypeSize.large))
        assertEquals(2, DashboardTileRow.capacity(0.dp, DynamicTypeSize.large))
    }

    @Test
    fun `closed the front of the list stands, open every tile`() {
        assertEquals(3, DashboardTileRow.shownCount(count = 7, capacity = 3, expanded = false))
        assertEquals(7, DashboardTileRow.shownCount(count = 7, capacity = 3, expanded = true))
        assertEquals(2, DashboardTileRow.shownCount(count = 2, capacity = 4, expanded = false))
        assertEquals(1, DashboardTileRow.shownCount(count = 5, capacity = 0, expanded = false))
    }

    @Test
    fun `with the asks tiles and charts, before them the one row, before that every tile`() {
        assertEquals(Shape.rowAndCharts, DashboardTileRow.shape(hasServerOrder = true, homeD = true))
        assertEquals(Shape.rowAndCharts, DashboardTileRow.shape(hasServerOrder = false, homeD = true))
        assertEquals(Shape.row, DashboardTileRow.shape(hasServerOrder = true, homeD = false))
        assertEquals(Shape.everyTile, DashboardTileRow.shape(hasServerOrder = false, homeD = false))
    }

    @Test
    fun `the columns of an open and a closed row`() {
        fun columns(shape: Shape, capacity: Int, shown: Int, expanded: Boolean = false) = DashboardTileRow.gridColumns(shape, capacity, shown, expanded)
        assertEquals(2, columns(Shape.rowAndCharts, 2, 2))
        assertEquals(2, columns(Shape.rowAndCharts, 2, 9, expanded = true))
        assertEquals(listOf(3, 4, 4, 5), listOf(3, 8, 7, 10).map { columns(Shape.rowAndCharts, 5, it) })
        assertEquals(4, columns(Shape.rowAndCharts, 4, 6))
        assertEquals(6, columns(Shape.rowAndCharts, 6, 11))
        assertEquals(5, columns(Shape.row, 5, 5))
        assertEquals(2, columns(Shape.row, 2, 2))
        assertNull(columns(Shape.row, 2, 9, expanded = true))
        assertNull(columns(Shape.everyTile, 2, 9))
    }

    private fun widget(id: String, chart: Boolean, order: Int, tile: Boolean = true) = DashboardWidgetConfig(id = id, visible = chart, tileVisible = tile, order = order)

    @Test
    fun `the charts follow their own switch and the saved order, the BMI right after the weight`() {
        val widgets = listOf(
            widget("steps", chart = true, order = 0), widget("weight", chart = true, order = 3, tile = false), widget("bp", chart = true, order = 1),
            widget("pulse", chart = false, order = 2), widget("bodyFat", chart = true, order = 4), widget("hrv", chart = true, order = 5), widget("mood", chart = true, order = 6),
        )
        val available = listOf(MetricKind.steps, MetricKind.weight, MetricKind.bmi, MetricKind.bloodPressure, MetricKind.pulse, MetricKind.hrv, MetricKind.mood).associateWith { it }
        assertEquals(listOf(MetricKind.steps, MetricKind.bloodPressure, MetricKind.weight, MetricKind.bmi, MetricKind.mood), DashboardHomeCharts.ordered(widgets, available))
        val weight = listOf(widget("weight", chart = true, order = 0))
        assertEquals(emptyList<Int>(), DashboardHomeCharts.ordered(weight, mapOf(MetricKind.bmi to 1, MetricKind.sleep to 2)))
        assertEquals(listOf(0, 1), DashboardHomeCharts.ordered(weight, mapOf(MetricKind.weight to 0, MetricKind.bmi to 1, MetricKind.sleep to 2)))
    }

    @Test
    fun `all values is offered only while a tile does not fit the row`() {
        assertTrue(DashboardTileRow.offersAllValues(Shape.row))
        assertFalse(DashboardTileRow.offersAllValues(Shape.rowAndCharts))
        assertFalse(DashboardTileRow.offersAllValues(Shape.everyTile))
        assertTrue(DashboardTileRow.offersAllValues(count = 5, capacity = 4))
        assertFalse(DashboardTileRow.offersAllValues(count = 4, capacity = 4))
        assertTrue(DashboardTileRow.offersAllValues(count = 2, capacity = 1))
    }

    @Test
    fun `the sleep tile in the row reads hours with one decimal`() {
        assertEquals("7.2", SleepCompositeTile.rowHours(7.2))
        assertEquals("—", SleepCompositeTile.rowHours(null))
        assertEquals("—", SleepCompositeTile.rowHours(Double.NaN))
    }

    private fun order(saved: List<String?>, server: List<String>?, pinned: Set<String> = emptySet()) = DashboardTileRow.ordered(saved, { it }, server, pinned)

    @Test
    fun `the server decides the row, a pin of this phone goes first, and what it does not name follows`() {
        assertEquals(listOf("bp", "sleep", "weight", "pulse"), order(listOf("weight", "bp", "pulse", "sleep"), listOf("bp", "steps", "sleep", "weight", "pulse")))
        val saved = listOf("weight", "bp", null, "pulse")
        assertEquals(saved, order(saved, server = null))
        assertEquals(listOf("bp", "weight", null, "hrv"), order(listOf("weight", null, "hrv", "bp"), listOf("bp", "weight")))
        assertEquals(listOf("pulse", "bp", "weight"), order(listOf("weight", "bp", "pulse"), listOf("bp", "weight", "pulse"), pinned = setOf("pulse")))
    }

    /** From `SavedTileOrderTests`. */
    @Test
    fun `a server that keeps the saved order offers no pin and none stands`() {
        assertFalse(DashboardTileRow.offersRowPin(Shape.rowAndCharts, savedTileOrder = true))
        assertTrue(DashboardTileRow.offersRowPin(Shape.rowAndCharts, savedTileOrder = false))
        assertFalse(DashboardTileRow.offersRowPin(Shape.everyTile, savedTileOrder = false))
        assertEquals(emptySet<String>(), DashboardTileRow.livePinnedIds(setOf("bp"), savedTileOrder = true))
        assertEquals(setOf("bp"), DashboardTileRow.livePinnedIds(setOf("bp"), savedTileOrder = false))
    }
}
