package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.rowPinnedIds
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.DashboardTileRow.Shape
import dev.healthlog.android.util.localized
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** From `HomeDChosenTilesTests.swift`: every tile that was chosen stands, in the order of the web and by its names. */
class HomeDChosenTilesTests : RuleTest() {
    private val chosen = listOf("bp", "pulse", "mood", "sleep")
    private val world by lazy {
        HomeWorld().apply {
            val rows = (listOf("weight") + chosen + listOf("restingHeartRate", "steps", "bmi", "bodyFat")).withIndex().joinToString(",") { (order, id) ->
                """{"id":"$id","order":$order,"visible":true,"tileVisible":${id in chosen}}"""
            }
            layout = """{"version":1,"updatedAt":"2026-11-30T21:14:00.000Z","widgets":[$rows]}"""
            val resting = listOf("30" to 58, "29" to 57).joinToString(",") { (day, value) ->
                """{"id":"rhr-$day","type":"RESTING_HEART_RATE","value":$value,"unit":"bpm","measuredAt":"2026-11-${day}T05:00:00.000Z","source":"MANUAL"}"""
            }
            readings = """{"measurements":[$resting],"meta":{"total":2,"limit":400,"offset":0}}"""
        }
    }
    private val store get() = world.container.overview.dashboardStore
    private val layoutStore get() = world.container.overview.dashboardLayoutStore
    private val digest = ComprehensiveDigest(summaries = mapOf("PULSE" to MetricSummary(count = 2544, avg7 = 78.0, avg30 = 77.0), "RESTING_HEART_RATE" to MetricSummary(count = 188, avg7 = 58.0, avg30 = 59.0)))

    @Before
    fun load() = runBlocking {
        layoutStore.load()
        store.load()
        refreshTileStates(world.container)
    }

    private fun tiles(order: List<String>? = listOf("bp", "pulse", "sleep", "mood", "cardioRecovery", "restingHeartRate"), capacity: Int = 2) = DashboardTileRow.shownTiles(
        DashboardTileRow.ordered(
            DashboardMetricOrdering(store, layoutStore, moduleGate = null, family = null).orderedSlots(store.summary?.metrics.orEmpty(), digest),
            widgetId = { DashboardWidgetId.id(forMetricKind = it.layoutKind) },
            serverOrder = order,
            pinnedIds = layoutStore.layout.rowPinnedIds,
        ),
        shape = Shape.rowAndCharts, capacity = capacity, expanded = false,
    )

    private val inOrder = listOf(MetricKind.bloodPressure, MetricKind.restingHeartRate, MetricKind.sleep, MetricKind.mood)

    @Test
    fun `four chosen tiles all stand on a phone, in two rows`() {
        assertEquals(inOrder, tiles().map { it.metric.kind })
        assertEquals(MetricKind.pulse, tiles()[1].layoutKind)
        assertEquals(listOf("Blood pressure", "Resting heart rate", "Sleep", "Mood"), tiles().map { localized(it.metric.kind.descriptor.title) })
        assertEquals(2, DashboardTileRow.gridColumns(Shape.rowAndCharts, capacity = 2, shownCount = 4, expanded = false))
        assertEquals(4, tiles(capacity = 6).size)
        assertEquals(4, DashboardTileRow.gridColumns(Shape.rowAndCharts, capacity = 6, shownCount = 4, expanded = false))
    }

    @Test
    fun `without the order of the server the saved one holds`() =
        assertEquals(listOf(MetricKind.bloodPressure, MetricKind.restingHeartRate, MetricKind.mood, MetricKind.sleep), tiles(order = null).map { it.metric.kind })

    @Test
    fun `the one row of an older server still ends where it is full`() {
        val items = (1..4).toList()
        fun shown(shape: Shape, expanded: Boolean = false) = DashboardTileRow.shownTiles(items, shape, capacity = 2, expanded = expanded)
        assertEquals(listOf(1, 2), shown(Shape.row))
        assertEquals(listOf(items, items, items), listOf(shown(Shape.row, expanded = true), shown(Shape.rowAndCharts), shown(Shape.everyTile)))
    }

    /** A dose was marked: the summary comes anew, and the tile the server knows nothing of stays. */
    @Test
    fun `a new summary keeps the tile of the resting heart rate`() = runBlocking {
        val line = tiles()[1].metric.sparkline
        assertEquals("its readings drew its line", listOf(57.0, 58.0), line)
        world.pulse = 76.0
        store.refresh(force = true)
        assertEquals(76.0, store.summary?.metrics?.first { it.kind == MetricKind.pulse }?.latestValue)
        assertEquals(inOrder, tiles().map { it.metric.kind })
        assertEquals(line, tiles()[1].metric.sparkline)
        val before = store.summary
        store.refresh(force = true)
        assertEquals("the same answer changes nothing", before, store.summary)
    }

    @Test
    fun `the next account gets no tile of the one before`() = runBlocking {
        assertTrue(store.summary?.metrics.orEmpty().any { it.kind == MetricKind.restingHeartRate })
        store.clearOnLogout()
        store.load()
        assertFalse(store.summary?.metrics.orEmpty().any { it.kind == MetricKind.restingHeartRate })
    }
}
