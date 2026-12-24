package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.DawarichStatus
import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.models.DayMovementPayload
import dev.healthlog.android.models.DayRead
import dev.healthlog.android.models.MovementBlockAbsent
import dev.healthlog.android.models.MovementDay
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.repositories.RecordRepositoryTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** `MovementTests.swift` without its lines: what the server says about a day, and how the section walks through the days. The lines stand in the test of the page. */
class MovementTests : RecordRepositoryTest() {
    @get:Rule
    val main = MainThread()

    private val statusJSON =
        """{"connected":true,"configured":true,"homePlaceSet":true,"homeCountry":"DE","daysStored":5,"oldestDay":"2026-10-30","latestDay":"2026-11-03",""" +
            """"health":{"state":"ok","reason":"data_arriving","since":null,"action":null,"unavailable":[]}}"""
    private val dayJSON =
        """{"date":"2026-11-03","tz":"Europe/Berlin","counts":{"values":4,"entries":2},"readings":[{"type":"WEIGHT","value":81.2}],"sections":{"life":{"available":false,"reason":"not_shared"}},""" +
            """"movement":{"source":"dawarich","distance":{"unit":"km","total":42.7,"driving":31.2,"train":null},"placesVisited":6,"awayFromHomeMinutes":412,""" +
            """"travel":{"isTravelDay":true,"countryCode":"NL"},"fetchedAt":"2026-11-04T05:00:00.000Z"}}"""
    private val sample = DayMovement(DayMovement.Distance("km", total = 12.3, driving = null, train = null), placesVisited = 2, awayFromHomeMinutes = null, travel = null)

    private fun status(json: String) = hlJson.decodeFromString(DawarichStatus.serializer(), json)

    private fun day(json: String) = hlJson.decodeFromString(DayMovementPayload.serializer(), json)

    @Test
    fun `the status says whether it is connected and which days there are`() =
        assertEquals(DawarichStatus(connected = true, oldestDay = "2026-10-30", latestDay = "2026-11-03"), status(statusJSON))

    @Test
    fun `a status without days, with a day that is none or without anything is read`() {
        assertEquals(DawarichStatus(connected = true), status("""{"connected":true,"oldestDay":null,"latestDay":null}"""))
        assertNull(status("""{"connected":true,"latestDay":"2026-02-30"}""").latestDay)
        assertEquals(DawarichStatus(connected = false), status("{}"))
    }

    @Test
    fun `the movement of a day is read as it is given`() {
        val movement = checkNotNull(day(dayJSON).movement)
        assertEquals(DayMovement.Distance("km", total = 42.7, driving = 31.2, train = null), movement.distance)
        assertEquals(6 to 412, movement.placesVisited to movement.awayFromHomeMinutes)
        assertEquals(DayMovement.Travel(isTravelDay = true, countryCode = "NL"), movement.travel)
        assertTrue(movement.hasValues)
    }

    @Test
    fun `no movement, null and something else are all none`() {
        assertNull(day("""{"date":"2026-11-03","tz":"Europe/Berlin"}""").movement)
        assertNull(day("""{"date":"2026-11-03","movement":null}""").movement)
        assertNull(day("""{"date":"2026-11-03","movement":"soon"}""").movement)
    }

    @Test
    fun `null is never nought`() {
        val movement = checkNotNull(
            day(
                """{"movement":{"source":"dawarich","distance":{"unit":"mi","total":null,"driving":null,"train":null},"placesVisited":null,"awayFromHomeMinutes":null,"travel":null}}""",
            ).movement,
        )
        assertEquals(DayMovement(DayMovement.Distance("mi", null, null, null), null, null, null), movement)
        assertFalse(movement.hasValues)
    }

    @Test
    fun `a distance without a unit is none`() =
        assertNull(checkNotNull(day("""{"movement":{"distance":{"total":12.5},"placesVisited":2}}""").movement).distance)

    @Test
    fun `movement null and no movement at all are two things`() {
        assertTrue(day("""{"movement":null}""").blockPresent)
        assertFalse(day("""{"date":"2026-11-03"}""").blockPresent)
    }

    @Test
    fun `the status and the day are one request each`() = main.run {
        val repository = MovementRepository(World(server).api)
        server.answer = { Answer.data(if (it.url.encodedPath == "/api/dawarich/status") statusJSON else dayJSON) }
        assertEquals("2026-11-03", repository.status().latestDay)
        assertEquals(6, repository.movement(on = "2026-11-03")?.placesVisited)
        assertEquals(listOf("GET /api/dawarich/status", "GET /api/day/2026-11-03"), server.asked)
    }

    @Test
    fun `for the record of somebody else nothing is asked and the section stays away`() = main.run {
        val api = World(server).api
        api.selectAccount(
            hlJson.decodeFromString(
                AccountAccessEntry.serializer(),
                """{"accountId":"fixture-record","username":"fixture","access":"read","level":"read","recordKind":"shared","sections":null,"canWrite":false}""",
            ),
        )
        server.answer = { Answer.data(statusJSON) }
        val store = MovementStore(MovementRepository(api))
        store.load()
        assertEquals(MovementStore.Phase.hidden, store.phase)
        assertEquals(emptyList<String>(), server.asked)
    }

    private val asked = CopyOnWriteArrayList<String>()

    private fun store(
        status: DawarichStatus = DawarichStatus(connected = true, oldestDay = "2026-10-30", latestDay = "2026-11-03"),
        today: String = "2026-11-05",
        days: (String) -> DayMovement? = { sample },
    ) = MovementStore(
        fetchStatus = { status },
        fetchDay = {
            asked += it
            DayRead(days(it))
        },
        today = { today },
    )

    private fun loaded(movement: DayMovement?) = MovementStore.DayPhase.Loaded(movement)

    @Test
    fun `not connected says so and asks for no day`() = main.run {
        val store = store(DawarichStatus(connected = false))
        store.load()
        assertEquals(MovementStore.Phase.notConnected, store.phase)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `connected without a day says that there is none`() = main.run {
        val store = store(DawarichStatus(connected = true))
        store.load()
        assertEquals(MovementStore.Phase.noData, store.phase)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `it begins on the latest day`() = main.run {
        val store = store()
        store.load()
        assertEquals(MovementStore.Phase.ready to "2026-11-03", store.phase to store.selectedDay)
        assertEquals(loaded(sample), store.dayPhase)
        assertEquals(listOf("2026-11-03"), asked)
    }

    @Test
    fun `a refusal and a server without the route close the section`() = main.run {
        val refusals = listOf(
            HLError.ModuleDisabled("environment"), HLError.Server(403, "sharing.client.access.denied", ""), HLError.Server(404, null, "Not found"),
        )
        for (refusal in refusals) {
            val store = MovementStore(fetchStatus = { throw refusal }, fetchDay = { DayRead(sample) }, today = { "2026-11-05" })
            store.load()
            assertEquals("$refusal", MovementStore.Phase.hidden, store.phase)
        }
    }

    @Test
    fun `a server that knows no movement closes the section`() = main.run {
        val store = store { throw MovementBlockAbsent() }
        store.load()
        assertEquals(MovementStore.Phase.hidden, store.phase)
    }

    @Test
    fun `a first day without movement keeps the section`() = main.run {
        val store = store { null }
        store.load()
        assertEquals(MovementStore.Phase.ready, store.phase)
        assertEquals(loaded(null), store.dayPhase)
    }

    @Test
    fun `a status that failed can be tried again`() = main.run {
        var tries = 0
        val store = MovementStore(
            fetchStatus = {
                tries += 1
                if (tries == 1) throw HLError.Server(502, null, "")
                DawarichStatus(connected = true, latestDay = "2026-11-03")
            },
            fetchDay = { DayRead(sample) },
            today = { "2026-11-05" },
        )
        store.load()
        assertEquals(MovementStore.Phase.failed, store.phase)
        store.retry()
        assertEquals(MovementStore.Phase.ready, store.phase)
        assertEquals(loaded(sample), store.dayPhase)
    }

    @Test
    fun `a day that failed keeps the way to its neighbours`() = main.run {
        val store = store { if (it == "2026-11-02") throw HLError.Server(500, null, "") else sample }
        store.load()
        store.step(by = -1)
        assertEquals(MovementStore.Phase.ready to "2026-11-02", store.phase to store.selectedDay)
        assertEquals(MovementStore.DayPhase.Failed, store.dayPhase)
        assertTrue(store.canGoBack && store.canGoForward)
    }

    @Test
    fun `a later day without movement is an empty day`() = main.run {
        val store = store { day -> sample.takeIf { day == "2026-11-03" } }
        store.load()
        store.step(by = -1)
        assertEquals(MovementStore.Phase.ready, store.phase)
        assertEquals(loaded(null), store.dayPhase)
    }

    @Test
    fun `going back ends on the oldest day, over the end of a month too`() = main.run {
        val store = store(DawarichStatus(connected = true, oldestDay = "2026-10-31", latestDay = "2026-11-01"))
        store.load()
        assertTrue(store.canGoBack)
        store.step(by = -1)
        assertEquals("2026-10-31", store.selectedDay)
        assertFalse(store.canGoBack)
        store.step(by = -1)
        assertEquals("2026-10-31", store.selectedDay)
        assertEquals(listOf("2026-11-01", "2026-10-31"), asked)
    }

    @Test
    fun `going on ends today, over the end of a year too`() = main.run {
        val store = store(DawarichStatus(connected = true, latestDay = "2026-12-31"), today = "2027-01-01")
        store.load()
        assertTrue(store.canGoForward)
        store.step(by = 1)
        assertEquals("2027-01-01", store.selectedDay)
        assertFalse(store.canGoForward)
        store.step(by = 1)
        assertEquals(listOf("2026-12-31", "2027-01-01"), asked)
    }

    @Test
    fun `a day that is tomorrow here begins today`() = main.run {
        val store = store(DawarichStatus(connected = true, latestDay = "2026-11-06"))
        store.load()
        assertEquals("2026-11-05", store.selectedDay)
        assertFalse(store.canGoForward)
    }

    @Test
    fun `a day seen before stands at once and is asked for again`() = main.run {
        val store = store()
        store.load()
        store.step(by = -1)
        store.step(by = 1)
        assertEquals(loaded(sample), store.dayPhase)
        assertEquals(listOf("2026-11-03", "2026-11-02", "2026-11-03"), asked)
    }

    @Test
    fun `loading again keeps the day`() = main.run {
        val store = store()
        store.load()
        store.step(by = -1)
        store.load()
        assertEquals("2026-11-02", store.selectedDay)
    }

    @Test
    fun `days step over months, years and the leap day`() {
        val steps = listOf(
            Triple("2026-11-01", -1, "2026-10-31"), Triple("2026-03-01", -1, "2026-02-28"), Triple("2024-03-01", -1, "2024-02-29"),
            Triple("2026-12-31", 1, "2027-01-01"), Triple("2026-03-29", 1, "2026-03-30"), Triple("2026-10-25", -1, "2026-10-24"),
        )
        for ((start, offset, expected) in steps) assertEquals(expected, MovementDay.shift(start, by = offset))
    }

    @Test
    fun `what is no day does not step, and today is the day of the device`() {
        assertNull(MovementDay.shift("2026-13-01", by = 1))
        assertNull(MovementDay.shift("yesterday", by = 1))
        val late = Instant.parse("2026-11-04T23:30:00Z")
        assertEquals("2026-11-05", MovementDay.today(late, ZoneId.of("Europe/Berlin")))
        assertEquals("2026-11-04", MovementDay.today(late, ZoneId.of("America/New_York")))
    }
}
