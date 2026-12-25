package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.screens.insights.IntradayDays
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One day of the pulse, and the way through the days. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntradayPulseStoreTests {
    @get:Rule
    val server = TestServer()
    private val zone = ZoneId.of("Europe/Berlin")
    private val store by lazy { IntradayPulseStore(IntradayPulseRepository(World(server).api)) }

    private fun day(date: String, buckets: String = """{"startMinute":540,"mean":87,"count":2,"min":85,"max":89}""") {
        server.answer = {
            Answer.data("""{"dateKey":"$date","timezone":"Europe/Berlin","bucketMinutes":10,"series":[$buckets],"baseline":76,"baselineSource":"resting","tension":null,"resolution":"tenMin"}""")
        }
    }

    @Test
    fun `an empty day at first draws no card`() = runBlocking {
        day("2026-07-24", buckets = "")
        store.load(zone)
        assertTrue(store.hasSettledOnce)
        assertFalse(store.hasContent || store.isPinnedToPastDay || store.loadFailed)
    }

    @Test
    fun `a day with a curve opens the card, and an empty one before it keeps the way back`() = runBlocking {
        day("2026-07-24")
        store.load(zone)
        assertTrue(store.hasContent)
        assertEquals(76.0, store.day?.drawableBaseline ?: 0.0, 0.0)
        day("2026-07-23", buckets = "")
        store.goToPreviousDay(zone)
        assertTrue(checkNotNull(store.day).series.isEmpty())
        assertFalse(store.hasContent)
        assertTrue(store.isPinnedToPastDay)
        assertFalse(store.isOnToday(zone))
    }

    @Test
    fun `the step to the next day ends at today and follows it again`() = runBlocking {
        val today = IntradayDays.dayKey(zone)
        val yesterday = checkNotNull(IntradayDays.shift(today, -1))
        day(today)
        store.load(zone)
        day(yesterday)
        store.goToPreviousDay(zone)
        assertEquals(yesterday, store.selectedDateKey)
        day(today)
        store.goToNextDay(zone)
        assertNull(store.selectedDateKey)
        assertTrue(store.isOnToday(zone))
        store.goToNextDay(zone)
        assertNull(store.selectedDateKey)
    }

    @Test
    fun `a module that is off is no failure`() = runBlocking {
        server.answer = { Answer.refusal(403, "MODULE_DISABLED") }
        store.load(zone)
        assertNull(store.day)
        assertFalse(store.hasContent || store.loadFailed)
    }

    @Test
    fun `a failed read keeps the curve of its own day and never shows it under another`() = runBlocking {
        day("2026-07-24")
        store.load(zone)
        server.answer = { Answer.refusal(400, "bad_request") }
        store.load(zone)
        assertNotNull("today's figures stand", store.dayOnScreen(zone))
        assertTrue(store.loadFailed)
        store.goToPreviousDay(zone)
        assertNull(store.day)
        assertNull(store.dayOnScreen(zone))
        assertTrue(store.loadFailed)
    }

    @Test
    fun `a sign-out takes the day and the place among the days`() = runBlocking {
        day("2026-07-24")
        store.load(zone)
        store.goToPreviousDay(zone)
        store.clearOnLogout()
        assertNull(store.day)
        assertNull(store.selectedDateKey)
        assertFalse(store.hasSettledOnce)
    }
}
