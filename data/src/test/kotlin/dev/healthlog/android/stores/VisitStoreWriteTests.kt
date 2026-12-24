package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.localized
import java.time.Instant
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

/** `VisitStoreWriteTests` and what of `VisitRetryTests` is about the store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VisitStoreWriteTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private val day: Instant = Instant.parse("2026-12-24T09:00:00Z")
    private val row = """{"id":"a","occurredAt":"2026-12-24T08:00:00.000Z","status":"DONE","kind":"ROUTINE"}"""
    private var write: () -> Answer = { Answer(500) }
    private var read: () -> Answer = { Answer.data(row) }
    private val undo = UndoCoordinator()

    @Before
    fun answer() {
        server.answer = {
            when {
                it.method != "GET" -> write()
                it.url.encodedPath == "/api/encounters" -> Answer.data("""{"upcoming":[],"past":[$row]}""")
                else -> read()
            }
        }
    }

    private suspend fun store() = VisitsStore(VisitsRepository(World(server).api), undo = undo, now = { day }).apply { load() }
    private fun writes() = server.asked.filterNot { it.startsWith("GET") }
    private val body = VisitCreate(occurredAt = day, status = "DONE", kind = "ROUTINE")

    @Test
    fun `a filed visit joins the list where its time puts it, with what went out filed against it`() = main.run {
        val store = store()
        write = { Answer.data("""{"id":"b","occurredAt":"2030-01-01T09:00:00.000Z","status":"PLANNED","kind":"ROUTINE"}""") }
        val saved = store.create(body.copy(documentIds = listOf("d1")), CreateAttempt())
        assertEquals("b", saved?.id)
        assertEquals(listOf("d1"), saved?.links?.documents?.map { it.id })
        assertEquals(listOf("b"), store.upcoming.map { it.id })
        assertEquals(listOf("a"), store.past.map { it.id })
        assertEquals(listOf("POST /api/encounters"), writes())
    }

    @Test
    fun `a refusal keeps the list and says why`() = main.run {
        val store = store()
        write = { Answer(422, """{"data":null,"error":"no"}""") }
        assertNull(store.create(body, CreateAttempt()))
        assertEquals(localized("visit.form.saveFailed"), store.lastError)
        assertEquals(listOf("a"), store.all.map { it.id })
        store.clearError()
        assertNull(store.lastError)
    }

    @Test
    fun `a lost answer is asked for again under the same key, and the visit is there once`() = main.run {
        val store = store()
        val attempt = CreateAttempt<VisitCreate>()
        write = { Answer(503) }
        assertNull(store.create(body, attempt))
        write = { Answer.data("""{"id":"b","occurredAt":"2026-12-24T07:00:00.000Z","status":"DONE","kind":"ROUTINE"}""") }
        assertNotNull(store.create(body, attempt))
        val keys = server.requests.filter { it.method == "POST" }.map { it.headers["Idempotency-Key"] }
        assertEquals(1, keys.toSet().size)
        assertEquals(listOf("a", "b"), store.all.map { it.id })
    }

    @Test
    fun `a deletion goes at once, offers its way back, and comes back when it is refused`() = main.run {
        val store = store()
        val visit = checkNotNull(store.visit(id = "a"))
        write = { Answer(409, """{"data":null,"error":"no"}""") }
        assertFalse(store.delete(visit))
        assertEquals(listOf("a"), store.all.map { it.id })
        assertNull(undo.current)
        write = { Answer.data("""{"deleted":true}""") }
        assertTrue(store.delete(visit))
        assertTrue(store.isEmpty)
        assertEquals(localized("visits.deleted"), undo.current?.message)
        write = { Answer.data(row) }
        undo.performUndo()
        assertEquals(listOf("a"), store.all.map { it.id })
        assertEquals("POST /api/encounters/a/restore", writes().last())
    }

    @Test
    fun `a visit deleted elsewhere counts as deleted and has nothing to restore`() = main.run {
        val store = store()
        write = { Answer(404, """{"data":null,"error":"gone"}""") }
        assertTrue(store.delete(checkNotNull(store.visit(id = "a"))))
        assertNull(undo.current)
    }

    @Test
    fun `a visit deleted elsewhere leaves the list when it is read, a failed read keeps it`() = main.run {
        val store = store()
        read = { Answer(409, """{"data":null,"error":"no"}""") }
        assertEquals(VisitsStore.RefreshResult.failed, store.refresh(id = "a"))
        assertNotNull(store.visit(id = "a"))
        read = { Answer(404, """{"data":null,"error":"gone"}""") }
        assertEquals(VisitsStore.RefreshResult.gone, store.refresh(id = "a"))
        assertNull(store.visit(id = "a"))
    }

    @Test
    fun `an edited visit deleted elsewhere leaves the list, another refusal keeps it`() = main.run {
        val store = store()
        val visit = checkNotNull(store.visit(id = "a"))
        val patch = VisitPatch(reason = RecordPatchField.Set("Control"))
        write = { Answer(422, """{"data":null,"error":"no"}""") }
        assertNull(store.update(visit, patch))
        assertNotNull(store.visit(id = "a"))
        write = { Answer(404, """{"data":null,"error":"gone"}""") }
        assertNull(store.update(visit, patch))
        assertNull(store.visit(id = "a"))
        assertEquals(localized("visits.notFound"), store.lastError)
    }

    @Test
    fun `a doctor that is gone is no visit that is gone`() = main.run {
        val store = store()
        write = { Answer.refusal(404, "encounter.practitioner-not-found") }
        assertNull(store.update(checkNotNull(store.visit(id = "a")), VisitPatch(reason = RecordPatchField.Set("x"))))
        assertNotNull(store.visit(id = "a"))
        assertEquals(localized("practitioners.notFound"), store.lastError)
    }

    @Test
    fun `without a change there is no request`() = main.run {
        val store = store()
        val visit = checkNotNull(store.visit(id = "a"))
        assertEquals(visit, store.update(visit, VisitPatch()))
        assertTrue(store.linkMedications(emptyList(), removing = emptyList(), `for` = "a"))
        assertEquals(emptyList<String>(), writes())
    }

    @Test
    fun `questions show at once and go back when the server refuses them`() = main.run {
        val store = store()
        val visit = checkNotNull(store.visit(id = "a"))
        write = { Answer.data(row) }
        assertTrue(store.saveQuestions(listOf(VisitQuestion(text = "Daily?")), `for` = visit))
        assertEquals(listOf("Daily?"), store.visit(id = "a")?.questions?.map { it.text })
        write = { Answer(422, """{"data":null,"error":"no"}""") }
        val asked = checkNotNull(store.visit(id = "a"))
        assertFalse(store.saveQuestions(emptyList(), `for` = asked))
        assertEquals(listOf("Daily?"), store.visit(id = "a")?.questions?.map { it.text })
        assertEquals(localized("visits.questions.saveFailed"), store.lastError)
    }

    @Test
    fun `a document and medications are filed against a visit and taken off`() = main.run {
        val store = store()
        write = { Answer.data("{}") }
        assertTrue(store.linkDocument("d1", to = "a"))
        assertTrue(store.linkMedications(listOf("m1"), removing = listOf("m2"), `for` = "a"))
        assertEquals(List(2) { "POST /api/encounters/a/links" } + "DELETE /api/encounters/a/links", writes())
        assertTrue(RelatedLink.Kind.medication.rawValue in server.requests.last().body?.utf8().orEmpty())
    }

    @Test
    fun `an older server or a grant without the visits has none, and nothing went wrong`() = main.run {
        server.answer = { Answer(403, """{"data":null,"error":"no"}""") }
        val store = store()
        assertTrue(store.isRouteMissing)
        assertNull(store.lastError)
        assertFalse(VisitsAvailability.isAvailable(serverVersion = "1.50.0", routeMissing = true))
        assertFalse(VisitsAvailability.isAvailable(serverVersion = "1.37.1", routeMissing = false))
        assertTrue(VisitsAvailability.isAvailable(serverVersion = null, routeMissing = false))
    }

    @Test
    fun `a visit of this morning is over although yesterday's answer had it ahead`() = main.run {
        server.answer = { Answer.data("""{"upcoming":[$row,$row],"past":[]}""") }
        val store = store()
        assertEquals(emptyList<String>(), store.upcoming.map { it.id })
        assertEquals("once, although it was sent twice", listOf("a"), store.past.map { it.id })
    }

    @Test
    fun `after a sign-out it is like a new one`() = assertClearsEverything(
        create = { VisitsStore(VisitsRepository(World(server).api), undo = undo, now = { day }) },
        fill = {
            main.run {
                server.answer = { request ->
                    when {
                        request.method != "GET" -> Answer(422, """{"data":null,"error":"no"}""")
                        request.url.encodedPath.endsWith("/procedures") -> Answer.data("""{"procedures":[$row]}""")
                        request.url.encodedPath == "/api/encounters" ->
                            Answer.data("""{"upcoming":[{"id":"n","occurredAt":"2030-01-01T09:00:00.000Z"}],"past":[$row]}""")
                        else -> Answer.data(row)
                    }
                }
                it.load()
                it.refresh("a")
                it.loadProcedures()
                it.create(body, CreateAttempt())
            }
        },
        clear = { it.clearOnLogout() },
        kept = mapOf(
            "isLoading" to "true only while a request runs, and the one who started it takes it back",
            "generation" to "counts the sign-outs, so that a late answer is dropped",
            "isRouteMissing" to "never beside what the test fills, and looked at on its own",
        ),
    )
}
