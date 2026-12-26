package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.PinToHomeContextMenu
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import dev.healthlog.android.stores.DashboardLayoutStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `DashboardTileRemoveFromHomeTests.swift`: the tile under the finger goes, also where the pulse shows the resting heart rate. */
class DashboardTileRemoveFromHomeTests : RuleTest() {
    private fun metric(kind: MetricKind, latest: Double) =
        DashboardMetric(kind.rawValue, kind, kind.rawValue, latest, null, "bpm", TrendIndicator.flat, listOf(latest - 1, latest + 1, latest), null)

    private val metrics = listOf(metric(MetricKind.weight, 72.0), metric(MetricKind.pulse, 80.0), metric(MetricKind.restingHeartRate, 61.0))
    private val digest = ComprehensiveDigest(summaries = mapOf("RESTING_HEART_RATE" to MetricSummary(count = 3, avg7 = 61.0, avg30 = 62.0)))
    private val both = listOf(MetricKind.weight, MetricKind.restingHeartRate)

    private fun layout(vararg hidden: String) = listOf("weight", "pulse", "restingHeartRate").withIndex()
        .joinToString(",", """{"version":1,"updatedAt":"2026-11-20T08:00:00.000Z","widgets":[""", "]}") { (order, id) -> """{"id":"$id","order":$order,"visible":true,"tileVisible":${id !in hidden}}""" }

    private fun shown(world: HomeWorld, store: DashboardLayoutStore) =
        DashboardMetricOrdering(world.container.overview.dashboardStore, store, moduleGate = null, family = null).orderedSlots(metrics, digest)

    /** What the menu of the tile does. */
    private suspend fun remove(slot: DashboardPulseTileSource.Slot, store: DashboardLayoutStore): Boolean =
        store.setPinned(forIds = PinToHomeContextMenu.widgetIds(kind = slot.layoutKind, shownKind = slot.metric.kind), pinned = false)

    /** On an account whose row an earlier app had hidden as well. */
    @Test
    fun `the place of the pulse goes with the resting heart rate it shows, and stays away`() = runBlocking {
        for (start in listOf(layout(), layout("restingHeartRate"))) {
            val world = HomeWorld().apply { layout = start }
            val store = world.container.overview.dashboardLayoutStore
            store.load()
            assertEquals(both, shown(world, store).map { it.metric.kind })
            assertTrue(remove(shown(world, store).last(), store))
            assertEquals(listOf(MetricKind.weight), shown(world, store).map { it.metric.kind })
            val sent = world.asked.last { it.method == "PUT" }.body
            for (id in listOf("pulse", "restingHeartRate")) assertTrue(sent, Regex("""\{[^{}]*"id":"$id"[^{}]*\}""").find(sent)?.value.orEmpty().contains(""""tileVisible":false"""))
        }
    }

    @Test
    fun `a save the server refuses is not done, and the tile stays`() = runBlocking {
        val world = HomeWorld().also { it.layout = layout() }
        val store = world.container.overview.dashboardLayoutStore
        store.load()
        world.writeStatus = 422
        assertFalse(remove(shown(world, store).last(), store))
        assertEquals(both, shown(world, store).map { it.metric.kind })
        assertNotNull(store.error)
    }
}
