package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DashboardLayoutStoreTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DashboardLayoutStoreTests {
    @get:Rule
    val server = TestServer()

    /** What the account has. A PUT comes back as it was sent. */
    private var stored = DashboardWidgetLayout.default
    private var refused: String? = null
    private val defaults = InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true))
    private val store by lazy { DashboardLayoutStore(DashboardRepository(World(server).api), defaults = defaults) }

    @Before
    fun answer() {
        server.answer = { request ->
            when {
                request.method == refused -> Answer(422, """{"data":null,"error":"no"}""")
                request.method == "PUT" -> Answer.data(request.body?.utf8().orEmpty())
                request.method == "DELETE" -> Answer.data(json(DashboardWidgetLayout.default))
                else -> Answer.data(json(stored))
            }
        }
    }

    private fun json(layout: DashboardWidgetLayout): String = encodeJSON(layout).decodeToString()

    private fun row(id: String, order: Int, visible: Boolean = true, tileVisible: Boolean = true) =
        DashboardWidgetConfig(id = id, visible = visible, tileVisible = tileVisible, order = order)

    private fun put(): List<DashboardWidgetLayout> =
        server.requests.filter { it.method == "PUT" }.map { decodeJSON<DashboardWidgetLayout>(checkNotNull(it.body).utf8().encodeToByteArray()) }

    private fun shows(id: String, layout: DashboardWidgetLayout = store.layout): Boolean? = layout.widgets.firstOrNull { it.id == id }?.effectiveTileVisible

    @Test
    fun loadDirectFetchPopulatesLayout() = runBlocking {
        stored = DashboardWidgetLayout(widgets = listOf(row("weight", 0), row("steps", 1)))
        store.load()
        assertEquals("the server decides, nothing is added", stored.widgets, store.layout.widgets)
        assertFalse(store.isShowingStaleCache)
        assertNull(store.error)
    }

    @Test
    fun toggleTileVisibleOptimistic() = runBlocking {
        store.load()
        assertEquals(false, shows("achievements"))
        store.toggleTileVisible(forId = "achievements")
        assertEquals(true, shows("achievements"))
        assertEquals(true, shows("achievements", put().single()))
    }

    @Test
    fun toggleTileVisibleRollback() = runBlocking {
        store.load()
        refused = "PUT"
        store.toggleTileVisible(forId = "sleep")
        assertEquals(true, shows("sleep"))
        assertNotNull(store.error)
    }

    /** A tile somebody just asked for shows, although it has no value yet. */
    @Test
    fun setPinnedRecordsExemption() = runBlocking {
        store.load()
        assertTrue(store.setPinned(forId = "achievements", pinned = true))
        assertEquals(setOf("achievements"), store.recentlyPinnedIds)
        assertTrue(store.setPinned(forId = "achievements", pinned = false))
        assertEquals(emptySet<String>(), store.recentlyPinnedIds)
    }

    @Test
    fun setPinnedRollbackDropsExemption() = runBlocking {
        store.load()
        refused = "PUT"
        assertFalse(store.setPinned(forId = "achievements", pinned = true))
        assertEquals(false, shows("achievements"))
        assertEquals(emptySet<String>(), store.recentlyPinnedIds)
        assertNotNull(store.error)
    }

    @Test
    fun reorderNormalisesOrder() = runBlocking {
        store.load()
        store.reorder(listOf("pulse", "weight", "bp"))
        assertEquals(listOf("pulse", "weight", "bp"), store.layout.widgets.sortedBy { it.order }.take(3).map { it.id })
        assertEquals(listOf(0, 1, 2), listOf("pulse", "weight", "bp").map { id -> store.layout.widgets.first { it.id == id }.order })
        assertNull(store.error)
    }

    /** The default of the server has widgets this app does not know. To send the own one would hide them on the web. */
    @Test
    fun resetToDefaultsDeletesAndReloads() = runBlocking {
        stored = DashboardWidgetLayout(widgets = listOf(row("weight", 0, visible = false, tileVisible = false)))
        store.load()
        assertEquals(1, store.layout.widgets.size)
        stored = DashboardWidgetLayout.default
        store.resetToDefaults()
        assertEquals(1, server.requests.count { it.method == "DELETE" })
        assertEquals(0, put().size)
        assertEquals(DashboardWidgetLayout.default.widgets, store.layout.widgets)
        assertNull(store.error)
    }

    @Test
    fun failedResetRollsBack() = runBlocking {
        stored = DashboardWidgetLayout(widgets = listOf(row("weight", 0, visible = false, tileVisible = false)))
        store.load()
        refused = "DELETE"
        store.resetToDefaults()
        assertEquals(1, store.layout.widgets.size)
        assertNotNull(store.error)
    }

    @Test
    fun clearOnLogoutResetsToDefault() = runBlocking {
        store.load()
        store.toggleTileVisible(forId = "sleep")
        store.clearOnLogout()
        assertEquals(DashboardWidgetLayout.default, store.layout)
        assertNull(store.lastUpdatedAt)
    }

    // MARK: - Tiles that came with later versions

    private val older = listOf(
        "weight", "bp", "pulse", "bodyFat", "mood", "bpInTarget", "medications", "sleep", "steps", "glucose", "totalBodyWater", "boneMass",
        "oxygenSaturation", "achievements", "vo2Max",
    )
    private val newer = setOf(
        "restingHeartRate", "hrv", "walkingSpeed", "walkingAsymmetry", "walkingStepLength", "bmi", "bodyTemperature", "walkingDoubleSupport",
        "respiratoryRate", "audioExposureEnvironment", "audioExposureHeadphone", "painNRS", "gripStrength", "waistCircumference", "waistToHeight",
    )

    private fun olderLayout() = DashboardWidgetLayout(widgets = older.mapIndexed { order, id -> row(id, order, tileVisible = id != "achievements") })

    private fun merged(rows: List<DashboardWidgetConfig>) = DashboardLayoutStore.mergedWithDefaults(DashboardWidgetLayout(widgets = rows))

    @Test
    fun mergedWithDefaultsAppendsMissingWidgetIds() {
        val merged = merged(olderLayout().widgets)
        assertEquals(newer, merged.widgets.map { it.id }.toSet() - older.toSet())
        assertEquals("once is enough", merged, DashboardLayoutStore.mergedWithDefaults(merged))
        for (id in newer) assertEquals(id, true, shows(id, DashboardWidgetLayout.default))
    }

    /** Hidden before the default of these seven changed: nobody can have chosen it. Every other hidden tile was hidden by a person. */
    @Test
    fun `only the seven of one old version are turned on again`() {
        val hidden = (older + newer).mapIndexed { order, id -> row(id, order, tileVisible = false) }
        val shown = merged(hidden).widgets.filter { it.effectiveTileVisible }.map { it.id }.toSet()
        assertEquals(setOf("sleep", "steps", "glucose", "totalBodyWater", "boneMass", "oxygenSaturation", "vo2Max"), shown)
    }

    @Test
    fun webHiddenTileSurvives() = runBlocking {
        defaults.removeObject(forKey = DashboardLayoutStore.defaultsMigrationKey)
        val rows = DashboardWidgetLayout.default.widgets
        stored = DashboardWidgetLayout(widgets = rows.map { if (it.id == DashboardWidgetId.weight) it.copy(visible = false, tileVisible = false) else it })
        assertEquals(stored, DashboardLayoutStore.mergedWithDefaults(stored))
        store.load()
        assertEquals("nothing is written over the choice made on the web", 0, put().size)
        assertEquals(false, shows("weight"))
        assertTrue(defaults.bool(forKey = DashboardLayoutStore.defaultsMigrationKey))
    }

    @Test
    fun mergedWithDefaultsAppendsAtTail() {
        val rows = listOf(row("pulse", 0), row("weight", 1), row("bp", 5))
        val merged = merged(rows)
        assertEquals(rows, merged.widgets.take(3))
        assertTrue(merged.widgets.drop(3).all { it.order >= 6 })
    }

    @Test
    fun loadAppendsMissingWidgetsAndPersists() = runBlocking {
        stored = olderLayout()
        store.load()
        assertEquals("the phone did this before", older, store.layout.widgets.map { it.id })
        assertEquals(0, put().size)
        defaults.removeObject(forKey = DashboardLayoutStore.defaultsMigrationKey)
        store.load()
        assertEquals((older + newer).toSet(), store.layout.widgets.map { it.id }.toSet())
        assertEquals(DashboardWidgetLayout.default.widgets.size, put().single().widgets.size)
        assertTrue(defaults.bool(forKey = DashboardLayoutStore.defaultsMigrationKey))
    }
}
