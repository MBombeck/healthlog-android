package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skipping and moving a check-up, and what was done with it. The store never makes up a row: each one is the server's. */
class MeasurementReminderActionLedgerTests : StoreTest() {
    private val before = MeasurementReminderRow(
        id = "r1", label = "Stress ECG", measurementType = "PULSE", intervalDays = 90, rrule = null, endsOn = at(1_900_000_000),
        origin = MeasurementReminderRow.Origin.coach, notifyHour = 7, location = "Practice North", nextDueAt = at(1_800_000_000),
        lastSatisfiedAt = at(1_700_000_000), enabled = false, anchorDate = at(1_600_000_000), snoozedUntil = at(1_850_000_000),
        lastSkippedAt = at(1_750_000_000), skipCount = 4,
    )
    private val skipped = before.copy(nextDueAt = at(1_867_776_000), snoozedUntil = null, lastSkippedAt = at(1_860_000_000), skipCount = 5)
    private val snoozed = before.copy(nextDueAt = at(1_882_000_000), snoozedUntil = at(1_882_000_000))

    private fun at(seconds: Long): Instant = Instant.ofEpochSecond(seconds)
    private fun json(row: MeasurementReminderRow): String = hlJson.encodeToString(MeasurementReminderRow.serializer(), row)
    private fun event(id: String, kind: String) =
        """{"id":"$id","kind":"$kind","occurredAt":"2023-11-14T22:13:20.000Z","onTime":true,"source":"manual","createdAt":"2023-11-14T22:13:21.000Z"}"""

    private fun page(total: Int, vararg events: String, limit: Int = 50, offset: Int = 0) =
        Answer.data("""{"events":[${events.joinToString(",")}],"meta":{"total":$total,"limit":$limit,"offset":$offset}}""")

    /** A store that holds [before]. Everything but the list is answered by [answer]. */
    private suspend fun loaded(answer: (RecordedRequest) -> Answer): MeasurementRemindersStore {
        server.answer = { request -> if (request.url.encodedPath.endsWith("/measurement-reminders")) Answer.data("[${json(before)}]") else answer(request) }
        val store = MeasurementRemindersStore(MeasurementReminderRepository(world.api))
        store.load()
        assertEquals("all sixteen fields came through", listOf(before), store.reminders)
        server.requests.clear()
        return store
    }

    @Test
    fun `nothing moves until the server has answered`() = onMain {
        val asked = CompletableDeferred<Unit>()
        val gate = java.util.concurrent.CountDownLatch(1)
        val store = loaded {
            asked.complete(Unit)
            gate.await()
            Answer.data("""{"skipped":true,"reminder":${json(skipped)}}""")
        }
        var outcome: MeasurementReminderActionOutcome? = null
        val call = launch { outcome = store.skip("r1") }
        asked.await()
        assertEquals(listOf(before), store.reminders)
        assertEquals(mapOf("r1" to MeasurementReminderAction.skip), store.pendingAction)
        gate.countDown()
        call.join()
        assertEquals(MeasurementReminderActionOutcome.Applied, outcome)
        assertEquals("the row of the server and nothing else", listOf(skipped), store.reminders)
        assertEquals(emptyMap<String, MeasurementReminderAction>(), store.pendingAction)
        assertNull(store.error)
    }

    /** A key of the reminder instead of the tap would swallow the second real completion within a day. */
    @Test
    fun `every tap has a key of its own, and only its own repetitions share it`() = onMain {
        var refuse = true
        val store = loaded { request ->
            if (refuse) {
                refuse = false
                Answer(503)
            } else when (request.url.encodedPath.substringAfterLast('/')) {
                "skip" -> Answer.data("""{"skipped":true,"reminder":${json(skipped)}}""")
                "complete" -> Answer.data("""{"completed":true,"reminder":${json(skipped)}}""")
                else -> Answer.data(json(skipped))
            }
        }
        val taps = listOf<suspend () -> Unit>({ store.satisfy("r1") }, { store.complete("r1") }, { store.skip("r1") })
        val seen = mutableSetOf<String?>()
        for (tap in taps + taps) {
            server.requests.clear()
            refuse = true
            tap()
            val keys = server.requests.map { it.headers["Idempotency-Key"] }
            assertEquals("sent again after the 503", 2, keys.size)
            assertEquals(1, keys.toSet().size)
            assertTrue("a key nobody used before", !keys.first().isNullOrEmpty() && seen.add(keys.first()))
        }
    }

    @Test
    fun `a skip that changed nothing is an outcome and no failure`() = onMain {
        val store = loaded { Answer.data("""{"skipped":false,"reminder":${json(skipped)}}""") }
        assertEquals(MeasurementReminderActionOutcome.NoOp, store.skip("r1"))
        assertEquals(listOf(skipped), store.reminders)
        assertNull(store.error)
    }

    @Test
    fun `a failure keeps the row and gives the reason`() = onMain {
        val store = loaded { Answer(422, """{"data":null,"error":"until must be at least tomorrow"}""") }
        val refused = HLError.Server(status = 422, code = null, message = "until must be at least tomorrow")
        assertEquals(MeasurementReminderActionOutcome.Failed(refused), store.snooze("r1", until = "2020-01-01"))
        assertEquals(listOf(before), store.reminders)
        assertEquals(refused, store.error)
        assertEquals(emptyMap<String, MeasurementReminderAction>(), store.pendingAction)
    }

    @Test
    fun `an action the server does not have is taken away without an error`() = onMain {
        val store = loaded { Answer(404, """{"data":null,"error":"not found"}""") }
        assertTrue(store.supports(MeasurementReminderAction.skip, id = "r1"))
        assertEquals(MeasurementReminderActionOutcome.Unsupported, store.skip("r1"))
        assertFalse(store.supports(MeasurementReminderAction.skip, id = "r1"))
        assertTrue("one route says nothing about the others", store.supports(MeasurementReminderAction.snooze, id = "r1"))
        assertEquals(listOf(before), store.reminders)
        assertNull(store.error)
    }

    @Test
    fun `the day somebody picked goes out as it is`() = onMain {
        val store = loaded { Answer.data("""{"reminder":${json(snoozed)}}""") }
        assertEquals(MeasurementReminderActionOutcome.Applied, store.snooze("r1", until = "2026-08-25"))
        assertEquals(listOf("POST /api/measurement-reminders/r1/snooze"), server.asked)
        assertEquals("""{"until":"2026-08-25"}""", server.requests.single().body?.utf8())
        assertEquals(listOf(snoozed), store.reminders)
    }

    // MARK: - What was done

    @Test
    fun `the pages follow each other in the order of the server`() = onMain {
        val store = loaded { request ->
            if (request.url.queryParameter("offset") == null) {
                page(3, event("e3", "SATISFIED"), event("e2", "SKIPPED"), limit = 2)
            } else {
                page(3, event("e1", "SATISFIED"), limit = 2, offset = 2)
            }
        }
        store.loadHistory("r1")
        assertEquals(listOf("e3", "e2"), store.ledger("r1").events.map { it.id })
        assertTrue(store.ledger("r1").hasMore)
        store.loadHistory("r1")
        assertEquals(listOf("e3", "e2", "e1"), store.ledger("r1").events.map { it.id })
        assertFalse(store.ledger("r1").hasMore)
        assertEquals(listOf(null, "offset=2"), server.requests.map { it.url.encodedQuery })
    }

    @Test
    fun `an empty history is an answer, one the server does not have is not`() = onMain {
        val empty = loaded { page(0) }
        empty.loadHistory("r1")
        assertTrue(empty.ledger("r1").isLoaded)
        assertEquals(0, empty.ledger("r1").events.size)
        assertEquals("the four skips are older than the history", 4, empty.reminders.single().skipCount)

        val refused = loaded { Answer(404, """{"data":null,"error":"not found"}""") }
        refused.loadHistory("r1")
        assertTrue(refused.ledger("r1").isUnsupported)
        assertFalse(refused.ledger("r1").isLoaded)
        assertNull(refused.ledger("r1").error)
        assertFalse(refused.supports(MeasurementReminderAction.history, id = "r1"))
        assertNull(refused.error)
    }

    @Test
    fun `a page that fails keeps the ones before it`() = onMain {
        val store = loaded { request ->
            if (request.url.queryParameter("offset") == null) page(2, event("e2", "SATISFIED"), limit = 1) else Answer(422, """{"data":null,"error":"boom"}""")
        }
        store.loadHistory("r1")
        store.loadHistory("r1")
        assertEquals(listOf("e2"), store.ledger("r1").events.map { it.id })
        assertNotNull(store.ledger("r1").error)
        assertFalse(store.ledger("r1").isUnsupported)
        assertTrue(store.ledger("r1").hasMore)
    }

    @Test
    fun `how much is asked for is left to the server`() = onMain {
        val store = loaded { Answer(422, """{"data":null,"error":"limit must be between 1 and 100"}""") }
        store.loadHistory("r1", limit = 500)
        assertEquals("limit=500", server.requests.single().url.encodedQuery)
        assertNotNull(store.ledger("r1").error)
        assertFalse(store.ledger("r1").isUnsupported)
    }

    @Test
    fun `an open history is read again after an action, and gone after a sign-out`() = onMain {
        var skips = 0
        val store = loaded { request ->
            when {
                request.url.encodedPath.endsWith("/skip") -> {
                    skips += 1
                    Answer.data("""{"skipped":true,"reminder":${json(skipped)}}""")
                }
                skips == 0 -> page(1, event("e1", "SATISFIED"))
                else -> page(2, event("e2", "SKIPPED"), event("e1", "SATISFIED"))
            }
        }
        store.loadHistory("r1")
        assertEquals(listOf("e1"), store.ledger("r1").events.map { it.id })
        assertEquals(MeasurementReminderActionOutcome.Applied, store.skip("r1"))
        assertEquals(listOf("e2", "e1"), store.ledger("r1").events.map { it.id })
        assertEquals(2, store.ledger("r1").meta?.total)
        store.clearOnLogout()
        assertEquals(0, store.reminders.size + store.ledgers.size + store.unsupportedActions.size + store.pendingAction.size)
    }
}
