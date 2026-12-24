package dev.healthlog.android.stores

import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRange
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineValuePoint
import dev.healthlog.android.models.TimelineValueSeries
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.screens.timeline.TimelinePeriod
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The state of the page, from `TimelineNavigationAndStoreTests.swift` and
 * `TimelineAcrossTests.swift`. Where the page stands in the app comes with the page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TimelineStoreTest {
    private val today = checkNotNull(TimelineDay.number("2026-11-17"))

    private data class Call(val zoom: TimelineZoom, val from: String?, val to: String?, val values: List<String>)

    private val calls = mutableListOf<Call>()

    private fun read(dataFrom: String = "2023-11-18", weight: Boolean = true) = TimelineRead(
        zoom = TimelineZoom.quarter,
        range = TimelineRange(from = "2026-08-19", to = "2026-11-17", dataFrom = dataFrom),
        lanes = emptyList(),
        bucket = TimelineBucket.week,
        series = if (weight) {
            listOf(TimelineValueSeries(key = "WEIGHT", unit = "kg", points = listOf(TimelineValuePoint(t = "2026-11-09", mean = 88.0, count = 4))))
        } else {
            emptyList()
        },
    )

    private fun makeStore(defaults: UserDefaults = InMemoryUserDefaults(), answer: suspend (TimelineZoom) -> TimelineRead): TimelineStore =
        TimelineStore(TimelinePreferences(defaults), todayProvider = { today }) { zoom, from, to, values ->
            calls += Call(zoom, from, to, values)
            answer(zoom)
        }

    @Test
    fun `today is the day of the account and not of the phone`() {
        val instant = Instant.parse("2026-11-21T23:30:00Z")
        assertEquals(TimelineDay.number("2026-11-22"), TimelineStore.today(at = instant, timeZone = ZoneId.of("Asia/Tokyo")))
        assertEquals(TimelineDay.number("2026-11-21"), TimelineStore.today(at = instant, timeZone = ZoneId.of("America/Los_Angeles")))
    }

    @Test
    fun `with the module off nothing is read, on the chosen lines are asked for`() = runBlocking {
        val store = makeStore { read() }
        store.load(moduleOn = false)
        assertEquals(TimelineStore.Phase.ModuleOff, store.phase)
        assertEquals(emptyList<Call>(), calls)
        // While nobody knows, the server is the answer.
        store.load(moduleOn = null)
        assertEquals(read(), store.read)
        assertEquals(TimelinePreferences.defaultValues, calls.single().values)
        assertEquals(TimelineZoom.range, calls.single().zoom)
    }

    @Test
    fun `the switch reads at once`() = runBlocking {
        var serverOn = false
        val store = makeStore { if (serverOn) read() else throw HLError.ModuleDisabled("timeline") }
        store.load(moduleOn = null)
        assertEquals(TimelineStore.Phase.ModuleOff, store.phase)
        assertFalse(store.switchOn { false })
        assertEquals("a refused switch reads nothing", 1, calls.size)
        val switched = store.switchOn {
            serverOn = true
            true
        }
        assertTrue(switched)
        assertEquals(read(), store.read)
    }

    @Test
    fun `without a network the page offers another try`() = runBlocking {
        val store = makeStore { throw HLError.Offline }
        assertFalse(store.load(moduleOn = true))
        assertEquals(TimelineStore.Phase.Failed, store.phase)
    }

    @Test
    fun `three empty months of an older record open on everything, until the person picks a period`() = runBlocking {
        val store = makeStore { zoom -> read(weight = zoom != TimelineZoom.range) }
        store.load(moduleOn = true)
        assertEquals(TimelinePeriod.all, store.period)
        store.load(moduleOn = true)
        assertEquals(listOf(TimelineZoom.range, TimelineZoom.all), calls.map { it.zoom })
        assertEquals(TimelineDay.number("2023-11-18"), store.window.from)

        val picked = makeStore { read(weight = false) }
        picked.choose(TimelinePeriod.year)
        picked.choose(TimelinePeriod.quarter)
        picked.load(moduleOn = true)
        assertEquals(TimelinePeriod.quarter, picked.period)
    }

    @Test
    fun `an answer for a window that was left counts for nothing`() = runBlocking {
        val held = CompletableDeferred<TimelineRead>()
        var first = true
        val store = makeStore { if (first) held.await().also { first = false } else read() }
        val overtaken = async { store.load(moduleOn = true) }
        while (calls.isEmpty()) yield()
        store.choose(TimelinePeriod.month)
        held.complete(read(weight = false))
        assertFalse(overtaken.await())
        assertNull(store.read)
        assertTrue(store.load(moduleOn = true))
        assertEquals(read(), store.read)
    }

    @Test
    fun `lines and lanes are remembered on the phone`() = runBlocking {
        val defaults = InMemoryUserDefaults()
        val store = makeStore(defaults) { read() }
        store.choose(TimelinePeriod.halfYear)
        store.load(moduleOn = true)
        assertEquals(Call(TimelineZoom.range, "2026-06-04", "2026-11-17", TimelinePreferences.defaultValues), calls.single())
        store.setValue("lab:bm_ggt", shown = true)
        store.setValue("WEIGHT", shown = false)
        store.setLane(TimelineLaneKey.visits, shown = false)
        assertEquals(listOf("BLOOD_PRESSURE_SYS", "RESTING_HEART_RATE", "lab:bm_ggt"), TimelinePreferences(defaults).values)
        assertEquals(setOf(TimelineLaneKey.visits), TimelinePreferences(defaults).hiddenLanes)
        store.setLane(TimelineLaneKey.visits, shown = true)
        assertEquals(emptySet<TimelineLaneKey>(), TimelinePreferences(defaults).hiddenLanes)
    }

    @Test
    fun `the newest day with data is shown until one is picked`() = runBlocking {
        val store = makeStore { read() }
        store.load(moduleOn = true)
        assertEquals(TimelineDay.number("2026-11-09"), store.summaryDay)
        store.selectedDay = TimelineDay.number("2026-10-01")
        assertEquals(TimelineDay.number("2026-10-01"), store.summaryDay)
    }

    // MARK: - The visit

    private val moves = mutableListOf<String>()
    private val session = TimelineSession().apply {
        turns = TimelineTurns(
            allow = { moves += if (it) "allow" else "disallow" },
            requestAcross = { moves += "across" },
            requestUpright = { moves += "upright" },
        )
    }

    @Test
    fun `an opening is answered once, and the store outlives the page but not the account`() {
        session.noteOpened()
        assertTrue(session.takeOpenRequest())
        assertFalse(session.takeOpenRequest())
        val store = makeStore { read() }
        session.store = store
        assertSame(store, session.store)
        session.noteOpened()
        session.reset()
        assertNull(session.store)
        assertFalse(session.takeOpenRequest())
    }

    @Test
    fun `the X turns the phone upright first and closes the page under it`() {
        session.openAcross()
        session.openAcross()
        assertEquals(listOf("allow", "across"), moves)
        session.closeAcross()
        assertEquals(listOf("allow", "across", "upright", "disallow"), moves)
        assertEquals(1, session.closeRequests)
        // A sign-out without the full screen turns nothing.
        session.reset()
        assertEquals(4, moves.size)
    }

    @Test
    fun `a link takes the full screen and the chart down and leaves the page alone`() {
        session.openAcross()
        session.openFullChart()
        session.leaveAcrossForLink()
        assertFalse(session.showsAcross)
        assertFalse(session.showsFullChart)
        assertEquals(listOf("allow", "across", "upright", "disallow"), moves)
        assertEquals(0, session.closeRequests)
    }

    @Test
    fun `the chart stands in one place, on the page or on the full screen`() {
        for (acrossIsUp in listOf(true, false)) {
            val places = listOf(true, false).map { TimelineSession.presentsFullChart(shown = true, acrossIsUp = acrossIsUp, fromAcross = it) }
            assertEquals(listOf(acrossIsUp, !acrossIsUp), places)
            assertFalse(TimelineSession.presentsFullChart(shown = false, acrossIsUp = acrossIsUp, fromAcross = acrossIsUp))
        }
    }
}
