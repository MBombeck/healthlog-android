package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.PractitionerWrite
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.PractitionersRepository
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `VisitRetryTests.swift`: a list read before something else was filed, an answer lost on the way, a second try after a failed link, and a server that ignores `offset`. */
class VisitRetryTests : StoreTest() {
    private val day = Instant.parse("2027-01-15T08:00:00Z")

    /** Answers in order; the last one stands for every request after it. */
    private fun serve(vararg answers: Answer) {
        server.requests.clear()
        server.answer = { answers[minOf(server.requests.size, answers.size) - 1] }
    }

    private fun detail(vararg labs: String) =
        Answer.data("""{"id":"a","occurredAt":"2027-01-15T07:00:00.000Z","status":"DONE","links":{"documents":[],"labResults":[${labs.joinToString(",") { """{"id":"$it","label":"$it"}""" }}],"conditions":[]}}""")

    private suspend fun visits(): VisitsStore {
        serve(Answer.data("""{"upcoming":[],"past":[{"id":"a","occurredAt":"2027-01-15T07:00:00.000Z","status":"DONE"}]}"""))
        return VisitsStore(VisitsRepository(world.api), now = { day }).apply { load() }
    }

    private fun bodies() = server.requests.map { it.body?.utf8().orEmpty() }

    @Test
    fun `an edit starts from what the server has now, and never from memory`() = onMain {
        val store = visits()
        serve(detail("A"), detail("A", "B"), Answer(409, """{"data":null,"error":"no"}"""))
        assertEquals(RecordRefreshResult.read, store.refresh(id = "a"))
        assertEquals("filed since the list was read", listOf("A", "B"), store.fresh(id = "a")?.links?.labResults?.map { it.id })
        assertNull(store.fresh(id = "a"))
        assertNotNull("it stays in the list", store.visit(id = "a"))
    }

    @Test
    fun `a failed link leaves its sentence only until the second try lands`() = onMain {
        val store = visits()
        serve(Answer(422, """{"data":null,"error":"no"}"""), Answer.data("{}"))
        assertFalse(store.linkMedications(listOf("m1"), removing = emptyList(), `for` = "a"))
        assertEquals(localized("visits.linkFailed"), store.lastError)
        // The visit itself is saved by then: the change is empty.
        assertNotNull(store.update(checkNotNull(store.visit(id = "a")), VisitPatch()))
        assertNull(store.lastError)
        assertTrue(store.linkMedications(listOf("m1"), removing = emptyList(), `for` = "a"))
        assertNull(store.lastError)
    }

    @Test
    fun `after a lost answer and one more sentence the first try goes out unchanged`() = onMain {
        val store = visits()
        serve(Answer.lost)
        val attempt = CreateAttempt<VisitCreate>()
        val first = VisitCreate(occurredAt = day, status = "DONE", kind = "OTHER", reason = "Husten")
        assertNull(store.create(first, attempt))
        val sent = server.requests.toList()
        serve(Answer.data("""{"id":"b","occurredAt":"2027-01-15T08:00:00.000Z","status":"DONE","kind":"OTHER","reason":"Husten"}"""))
        assertNotNull(store.create(first.copy(reason = "Husten seit Montag"), attempt))
        assertEquals("what is left to say goes out as an edit", first, attempt.filed)
        assertTrue(bodies().toString(), bodies().all { "\"reason\":\"Husten\"" in it })
        assertEquals(1, (sent + server.requests).map { it.headers["Idempotency-Key"] }.toSet().size)
    }

    @Test
    fun `an address book entry whose answer was lost is added once`() = onMain {
        val store = PractitionersStore(PractitionersRepository(world.api))
        serve(Answer.lost)
        val attempt = CreateAttempt<PractitionerWrite>()
        val body = PractitionerWrite(name = RecordPatchField.Set("Dr. Weber"))
        store.create(body, attempt)
        serve(Answer.data("""{"id":"p1","name":"Dr. Weber"}"""))
        assertTrue(store.create(body.copy(phone = RecordPatchField.Set("0800 1")), attempt) is PractitionersStore.SaveResult.Saved)
        assertEquals(body, attempt.filed)
        assertTrue(bodies().none { "phone" in it })
        assertEquals(listOf("p1"), store.entries.map { it.id })
    }

    private fun page(from: Int, count: Int) = Answer.data((from until from + count).joinToString(",", "[", "]") { """{"id":"p$it","name":"Name $it"}""" })

    @Test
    fun `a long address book is read to its end, and one that ignores offset ends too`() = onMain {
        val limit = PractitionersRepository.pageLimit
        serve(page(0, limit), page(limit, 3))
        assertEquals(limit + 3, PractitionersRepository(world.api).list().size)
        assertEquals("$limit", server.requests.last().url.queryParameter("offset"))
        serve(page(0, limit))
        assertEquals(limit, PractitionersRepository(world.api).list().size)
        assertEquals(2, server.requests.size)
    }
}
