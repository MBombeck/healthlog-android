package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.repositories.RecordRepositoryTest
import dev.healthlog.android.repositories.SeizuresRepository
import java.time.Duration
import java.time.Instant
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** `SeizureOlderEventsTests.swift`: the diary holds 90 days, and a link or a "load more" reaches further back. */
class SeizureOlderEventsTests : RecordRepositoryTest() {
    @get:Rule
    val main = MainThread()

    private val today: Instant = Instant.parse("2026-11-30T12:00:00Z")
    private val recent = event("e-new", "2026-11-25T08:00:00.000Z")
    private val old = event("e-old", "2025-03-10T20:00:00.000Z")

    private fun event(id: String, onset: String, note: String? = null) =
        """{"id":"$id","typeProfileId":null,"onsetAt":"$onset","durationSec":60,"durationSource":"ESTIMATED","note":${note?.let { "\"$it\"" }}}"""

    private fun diary(vararg events: String, truncated: Boolean = false) = Answer.data(
        """{"types":[],"settings":{"rule":{"count":2,"windowHours":24}},"events":[${events.joinToString(",")}],""" +
            """"summary":{"from":"2026-09-01T00:00:00.000Z","to":"2026-11-30T00:00:00.000Z","days":90,"seizures":1,"seizureDays":1,""" +
            """"streak":{"daysSinceLast":5,"longestFreeDays":40},"clusters":[],"niceClusterCount":0},"truncated":$truncated}""",
    )

    private fun store(eventRead: Boolean = false) = SeizuresStore(
        repository = SeizuresRepository(World(server).api), timerStore = SeizureTimerStore(url = null), eventReadOpen = { eventRead }, now = { today },
    )

    private fun RecordedRequest.day(name: String): Instant? = url.queryParameter(name)?.let(Instant::parse)

    /** The diary answers [recent], a span of its own [older]. */
    private fun answer(vararg older: String) {
        server.answer = { if (it.day("from") == null) diary(recent) else diary(*older) }
    }

    private fun days(from: Instant?, to: Instant?): Double = Duration.between(checkNotNull(from), checkNotNull(to)).toMillis() / 86_400_000.0

    @Test
    fun `a link without a day reads the diary and then three years once`() = main.run {
        answer(recent, old)
        val store = store()
        store.resolve(eventID = "e-old")
        assertEquals("2025-03-10T20:00:00.000Z", store.event(id = "e-old")?.onsetAt)
        assertEquals(emptySet<String>(), store.notFoundIDs + store.lookingUpIDs)
        assertEquals("no read of a single seizure", List(2) { "GET /api/seizures" }, server.asked)
        val span = server.requests.last()
        assertEquals(today, span.day("to"))
        val days = days(span.day("from"), span.day("to"))
        assertTrue("$days", days <= 3 * 365 && days > 3 * 365 - 1)
    }

    @Test
    fun `a link that knows its day reads the days around it`() = main.run {
        answer(old)
        val store = store()
        val day = Instant.parse("2025-03-10T12:00:00Z")
        store.resolve(eventID = "e-old", near = day)
        assertNotNull(store.event(id = "e-old"))
        assertEquals(2, server.requests.size)
        val from = checkNotNull(server.requests.last().day("from"))
        val to = checkNotNull(server.requests.last().day("to"))
        assertTrue("$from $to", from < day && to > day && days(from, to) <= 5)
    }

    @Test
    fun `a server that reads a single seizure is asked for it alone`() = main.run {
        for (answer in listOf(old, """{"event":$old}""")) {
            server.requests.clear()
            server.answer = { if (it.url.encodedPath == "/api/seizures/events/e-old") Answer.data(answer) else diary(recent) }
            val store = store(eventRead = true)
            store.resolve(eventID = "e-old")
            assertNotNull(answer, store.event(id = "e-old"))
            assertEquals(listOf("GET /api/seizures", "GET /api/seizures/events/e-old"), server.asked)
            assertTrue(server.requests.all { it.day("from") == null })
        }
    }

    @Test
    fun `not found is said only when the server has it nowhere`() = main.run {
        for (eventRead in listOf(false, true)) {
            server.answer = { if (it.url.encodedPath == "/api/seizures/events/gone") Answer(404, """{"data":null,"error":"Not found"}""") else diary(recent) }
            val store = store(eventRead)
            store.resolve(eventID = "gone")
            assertNull(store.event(id = "gone"))
            assertEquals("$eventRead", setOf("gone"), store.notFoundIDs)
            assertNull("gone is no failure", store.lastError)
        }
    }

    @Test
    fun `an old seizure is changed like a new one and read back changed`() = main.run {
        var isEdited = false
        val edited = event("e-old", "2025-03-10T20:00:00.000Z", note = "edited")
        server.answer = {
            when {
                it.method == "PATCH" -> Answer.data(edited).also { isEdited = true }
                it.day("from") != null -> diary(if (isEdited) edited else old)
                else -> diary(recent)
            }
        }
        val store = store()
        store.resolve(eventID = "e-old")
        val event = checkNotNull(store.event(id = "e-old"))
        assertNotNull(store.update(event.id, SeizureEventWrite(mode = SeizureEventWrite.Mode.update, onsetAt = event.onsetAt, note = "edited")))
        assertEquals("edited", store.event(id = "e-old")?.note)
        assertNull(store.lastError)
    }

    @Test
    fun `loading more goes back 90 days at a time, up to three years`() = main.run {
        answer(old, recent)
        val store = store()
        store.load()
        assertEquals(listOf("e-new"), store.events.map { it.id })
        assertTrue(store.canLoadOlder)
        store.loadOlder()
        assertEquals(180, store.reachDays)
        assertEquals("each once, the newest first", listOf("e-new", "e-old"), store.events.map { it.id })
        assertEquals("the figures stay those of the window", 90, store.diary?.summary?.days)
        val first = server.requests.last()
        assertEquals(today.minus(Duration.ofDays(180)), first.day("from"))
        assertEquals("one day twice, none missing", today.minus(Duration.ofDays(89)), first.day("to"))
        var steps = 1
        while (store.canLoadOlder) {
            store.loadOlder()
            steps += 1
        }
        assertEquals(3 * 365 to 12, store.reachDays to steps)
        for (request in server.requests.drop(1)) assertTrue(days(request.day("from"), request.day("to")) <= 3 * 365)
    }

    @Test
    fun `reading again keeps how far back it went, signing out does not`() = main.run {
        answer(old)
        val store = store()
        store.load()
        store.loadOlder()
        store.load()
        assertEquals(listOf("e-new", "e-old"), store.events.map { it.id })
        assertEquals(today.minus(Duration.ofDays(180)), server.requests.last().day("from"))
        store.clearOnLogout()
        assertEquals(emptyList<Any>(), store.events + store.olderEvents)
        assertEquals(SeizuresStore.windowDays, store.reachDays)
    }

    @Test
    fun `an older part the server cut says so`() = main.run {
        server.answer = { if (it.day("from") == null) diary(recent) else diary(old, truncated = true) }
        val store = store()
        store.load()
        assertFalse(store.olderTruncated)
        store.loadOlder()
        assertTrue(store.olderTruncated)
    }

    /** The answer to an earlier delete may have been lost. */
    @Test
    fun `a rescue dose that is gone already counts as deleted, any other refusal does not`() = main.run {
        val dose = SeizureRescueDoseDTO(id = "dose-1", eventId = "e-new", medicationName = "Rescue", givenAt = "2026-11-25T08:05:00.000Z")
        var status = 404
        server.answer = { if (it.method == "DELETE") Answer.refusal(status, "refused") else diary(recent) }
        assertTrue(store().deleteRescueDose(dose))
        status = 500
        assertFalse(store().deleteRescueDose(dose))
    }
}
