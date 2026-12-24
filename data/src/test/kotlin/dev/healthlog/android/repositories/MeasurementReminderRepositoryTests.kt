package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MeasurementReminderCreate
import dev.healthlog.android.models.MeasurementReminderEventKind
import dev.healthlog.android.models.MeasurementReminderEventSource
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HLError
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The routes of the check-up reminders. The answers are those the iOS tests froze from server 1.37.20. */
class MeasurementReminderRepositoryTests : StoreTest() {
    private val repo by lazy { MeasurementReminderRepository(world.api) }

    private fun row(id: String, origin: String = "VORSORGE", satisfied: String? = null) =
        """{"id":"$id","label":"Annual blood test","measurementType":"WEIGHT","intervalDays":30,"rrule":null,"anchorDate":null,"endsOn":null,
         "origin":"$origin","notifyHour":9,"location":null,"nextDueAt":"2026-07-01T09:00:00.000Z",
         "lastSatisfiedAt":${satisfied?.let { "\"$it\"" }},"enabled":true}"""

    private val skipped = """{"id":"rem_skipped_0003","label":"Hautkrebs-Screening","measurementType":null,"intervalDays":365,"rrule":null,
         "anchorDate":null,"endsOn":null,"origin":"VORSORGE","notifyHour":10,"location":"Hautarztpraxis Mitte","nextDueAt":"2027-08-15T08:00:00Z",
         "lastSatisfiedAt":"2025-08-11T08:04:00Z","snoozedUntil":null,"lastSkippedAt":"2026-08-15T11:20:00Z","skipCount":3,"enabled":true}"""

    private val snoozed = """{"id":"rem_snoozed_0002","label":"Blutdruck messen","measurementType":"BLOOD_PRESSURE_SYS","intervalDays":30,"rrule":null,
         "anchorDate":null,"endsOn":null,"origin":"VORSORGE","notifyHour":8,"location":null,"nextDueAt":"2026-08-24T06:00:00Z",
         "lastSatisfiedAt":"2026-07-25T06:31:00Z","snoozedUntil":"2026-08-24T06:00:00Z","lastSkippedAt":null,"skipCount":0,"enabled":true}"""

    private fun body(index: Int = server.requests.lastIndex) = server.requests[index].body?.utf8().orEmpty()

    // MARK: - The list and its changes

    @Test
    fun `each route has its method and its path`() = onMain {
        server.answer = { Answer.data("[${row("r1")},${row("r2", origin = "COACH")}]") }
        val rows = repo.list()
        assertEquals(listOf(MeasurementReminderRow.Origin.vorsorge, MeasurementReminderRow.Origin.coach), rows.map { it.origin })

        server.answer = { Answer(201, """{"data":${row("new-1")}}""") }
        val new = repo.create(MeasurementReminderCreate(label = "Annual blood test", measurementType = "WEIGHT", intervalDays = 30), IdempotencyKey("key-1"))
        assertEquals("new-1", new.id)
        assertEquals("the same over every try of one form", "key-1", server.requests.last().headers["Idempotency-Key"])

        server.answer = { Answer.data(row("r1")) }
        repo.update(id = "r1", patch = MeasurementReminderUpdate(enabled = false))
        assertEquals("""{"enabled":false}""", body())

        server.answer = { Answer.data("""{"deleted":true}""") }
        repo.delete(id = "r1")

        assertEquals(
            listOf(
                "GET /api/measurement-reminders", "POST /api/measurement-reminders", "PATCH /api/measurement-reminders/r1",
                "DELETE /api/measurement-reminders/r1",
            ),
            server.asked,
        )
    }

    @Test
    fun `done is said with an empty object, and done twice is no error`() = onMain {
        val done = row("r1", satisfied = "2026-07-02T09:00:00.000Z")
        server.answer = { Answer.data(done) }
        assertNotNull(repo.satisfy(id = "r1").lastSatisfiedAt)
        for (first in listOf(true, false)) {
            server.answer = { Answer.data("""{"completed":$first,"reminder":$done}""") }
            val result = repo.complete(id = "r1")
            assertEquals(first, result.completed)
            assertEquals("r1", result.reminder.id)
        }
        assertEquals(listOf("satisfy", "complete", "complete").map { "POST /api/measurement-reminders/r1/$it" }, server.asked)
        for (index in 0..2) {
            assertEquals("{}", body(index))
            assertEquals("application/json", server.requests[index].headers["Content-Type"])
        }
    }

    // MARK: - Skip and snooze

    @Test
    fun `a skip has no body at all, and is no completion`() = onMain {
        server.answer = { Answer.data("""{"skipped":true,"reminder":$skipped}""") }
        val result = repo.skip(id = "rem_skipped_0003")
        val sent = server.requests.single()
        assertEquals("POST /api/measurement-reminders/rem_skipped_0003/skip", server.asked.single())
        assertEquals("", body())
        assertNull("then it says no type either", sent.headers["Content-Type"])
        assertFalse(sent.headers["Idempotency-Key"].isNullOrEmpty())
        assertTrue(result.skipped)
        assertEquals(3, result.reminder.skipCount)
        assertNotNull(result.reminder.lastSkippedAt)
        assertNull(result.reminder.snoozedUntil)
        assertEquals(Instant.parse("2025-08-11T08:04:00Z"), result.reminder.lastSatisfiedAt)

        server.answer = { Answer.data("""{"skipped":false,"reminder":$skipped}""") }
        assertFalse("somebody else was first", repo.skip(id = "rem_skipped_0003").skipped)
    }

    @Test
    fun `a snooze names a day and nothing else`() = onMain {
        server.answer = { Answer.data("""{"reminder":$snoozed}""") }
        val row = repo.snooze(id = "rem_snoozed_0002", until = "2026-08-24")
        assertEquals("POST /api/measurement-reminders/rem_snoozed_0002/snooze", server.asked.single())
        assertEquals("""{"until":"2026-08-24"}""", body())
        assertEquals("application/json", server.requests.single().headers["Content-Type"])
        assertEquals(Instant.parse("2026-08-24T06:00:00Z"), row.snoozedUntil)
        assertEquals(row.nextDueAt, row.snoozedUntil)
        assertNull(row.lastSkippedAt)
        assertEquals(0, row.skipCount)
    }

    @Test
    fun `the answers of the two are not taken for each other`() = onMain {
        server.answer = { Answer.data("""{"reminder":$snoozed}""") }
        assertNotNull(thrownBy { repo.skip(id = "rem_snoozed_0002") })
        server.answer = { Answer.data(snoozed) }
        assertNotNull(thrownBy { repo.snooze(id = "rem_snoozed_0002", until = "2026-08-24") })
    }

    // MARK: - History

    @Test
    fun `the history, the newest first, and its own count`() = onMain {
        server.answer = {
            Answer(
                200,
                """{"data":{"events":[
                 {"id":"evt_0003","kind":"SKIPPED","occurredAt":"2026-08-15T11:20:00Z","onTime":false,"source":"skip","createdAt":"2026-08-15T11:20:00Z"},
                 {"id":"evt_0002","kind":"SATISFIED","occurredAt":"2025-08-11T08:04:00Z","onTime":true,"source":"manual","createdAt":"2025-08-11T08:04:00Z"},
                 {"id":"evt_0001","kind":"SATISFIED","occurredAt":"2024-08-20T07:41:00Z","onTime":false,"source":"encounter","createdAt":"2024-08-20T07:41:00Z"}],
                 "meta":{"total":3,"limit":50,"offset":0}},"error":null,"meta":{"requestId":"req_history_page_1"}}""",
            )
        }
        val page = repo.history(id = "rem_skipped_0003")
        assertEquals("GET /api/measurement-reminders/rem_skipped_0003/history", server.asked.single())
        assertNull("the window of the server", server.requests.single().url.query)
        assertEquals(listOf(3, 50, 0), listOf(page.meta.total, page.meta.limit, page.meta.offset))
        assertEquals(listOf("evt_0003", "evt_0002", "evt_0001"), page.events.map { it.id })
        assertEquals(
            listOf(MeasurementReminderEventKind.Skipped, MeasurementReminderEventKind.Satisfied, MeasurementReminderEventKind.Satisfied),
            page.events.map { it.kind },
        )
        assertEquals(
            listOf(MeasurementReminderEventSource.Known.skip, MeasurementReminderEventSource.Known.manual, MeasurementReminderEventSource.Known.encounter),
            page.events.map { it.source },
        )
        assertEquals(listOf(false, true, false), page.events.map { it.onTime })
    }

    @Test
    fun `the window goes out as it was asked for, and an empty history is an answer`() = onMain {
        server.answer = { Answer.data("""{"events":[],"meta":{"total":0,"limit":50,"offset":0}}""") }
        val page = repo.history(id = "r1", limit = 25, offset = 50)
        assertEquals("limit=25&offset=50", server.requests.last().url.query)
        assertEquals(0 to 0, page.events.size to page.meta.total)
        server.answer = { Answer(422, """{"data":null,"error":"limit out of range"}""") }
        assertNotNull(thrownBy { repo.history(id = "r1", limit = 500) })
        assertEquals("limit=500", server.requests.last().url.query)
    }

    @Test
    fun `a word of a newer server is kept`() = onMain {
        server.answer = {
            Answer.data(
                """{"events":[{"id":"evt","kind":"POSTPONED","occurredAt":"2026-08-15T11:20:00Z","onTime":false,"source":"pharmacy_sync",
                 "createdAt":"2026-08-15T11:20:00Z"}],"meta":{"total":1,"limit":50,"offset":0}}""",
            )
        }
        val event = repo.history(id = "r1").events.single()
        assertEquals(MeasurementReminderEventKind.Unknown("POSTPONED"), event.kind)
        assertEquals(MeasurementReminderEventSource.Unknown("pharmacy_sync"), event.source)
        assertEquals("POSTPONED" to "pharmacy_sync", event.kind.wireValue to event.source.wireValue)
    }

    // MARK: - Refusals

    @Test
    fun `every refusal arrives, on all three routes`() = onMain {
        val routes: List<suspend () -> Unit> = listOf(
            { repo.skip(id = "r1") }, { repo.snooze(id = "r1", until = "2026-08-24") }, { repo.history(id = "r1") },
        )
        for (status in listOf(403, 404, 422, 401)) {
            server.answer = { Answer(status, """{"data":null,"error":"refused"}""") }
            for (route in routes) assertNotNull("$status", thrownBy(route))
        }
        server.answer = { Answer(429, """{"data":null,"error":"rate limited"}""") }
        for (route in routes) assertEquals(HLError.RateLimited(retryAfter = null), thrownBy(route))
    }
}
