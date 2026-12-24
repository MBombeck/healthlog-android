package dev.healthlog.android.stores

import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.models.environment.EnvironmentContextSummaryDTO
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The weather of a day without a movement read beside it. */
class DayWeatherTests {
    private val weather = DayWeather(low = 1.0, high = 5.0)
    private val asked = mutableListOf<String>()
    private fun context(days: Int = 3, latest: String? = "2027-01-03") = EnvironmentContextSummaryDTO(days = days, latestDate = latest, latestFetchedAt = null)
    private fun store(served: Boolean = true, fetch: suspend (String) -> DayWeather?) =
        DayWeatherStore(fetch = { asked += it; fetch(it) }, isServed = { served }, today = { "2027-01-03" })

    @Test
    fun `it opens on the last stored day and steps back past a day without one`() = runTest {
        val store = store { if (it == "2027-01-02") null else weather }
        store.load(context(days = 2))
        assertEquals("2027-01-03", store.selectedDay)
        assertEquals(DayWeatherStore.Phase.Loaded(weather), store.phase)
        assertFalse("never into the future", store.canGoForward)
        store.step(by = -1)
        assertEquals("a day without a row says so and keeps the switch", DayWeatherStore.Phase.Loaded(null), store.phase)
        store.step(by = -1)
        assertEquals("2027-01-01", store.selectedDay)
        assertEquals(DayWeatherStore.Phase.Loaded(weather), store.phase)
        for (step in 0 until 31) store.step(by = -1)
        assertEquals("a gap locks no older day away", "2026-12-01", store.selectedDay)
    }

    @Test
    fun `an older server is not asked, and without a stored day there is nothing`() = runTest {
        store(served = false) { weather }.load(context())
        store { weather }.load(context(days = 0))
        store { weather }.load(context(latest = null))
        assertEquals(emptyList<String>(), asked)
        val empty = store { DayWeather() }
        empty.load(context())
        assertEquals(DayWeatherStore.Phase.Hidden, empty.phase)
        assertNull(empty.selectedDay)
    }

    @Test
    fun `a movement day carries the weather itself`() = runTest {
        val store = store { weather }
        store.follow(MovementStore.Phase.failed, context())
        assertEquals(DayWeatherStore.Phase.Hidden, store.phase)
        store.follow(MovementStore.Phase.notConnected, context())
        assertEquals(DayWeatherStore.Phase.Loaded(weather), store.phase)
        store.follow(MovementStore.Phase.ready, context())
        assertEquals(DayWeatherStore.Phase.Hidden, store.phase)
    }

    @Test
    fun `a day that cannot be read offers to try again, one that was seen stays`() = runTest {
        var down = false
        val store = store { if (down) throw HLError.Server(500, null, "") else weather }
        store.load(context())
        down = true
        store.step(by = -1)
        assertEquals(DayWeatherStore.Phase.Failed, store.phase)
        store.step(by = 1)
        assertEquals(DayWeatherStore.Phase.Loaded(weather), store.phase)
        store.step(by = -1)
        down = false
        store.retry()
        assertTrue(store.phase is DayWeatherStore.Phase.Loaded)
    }
}
