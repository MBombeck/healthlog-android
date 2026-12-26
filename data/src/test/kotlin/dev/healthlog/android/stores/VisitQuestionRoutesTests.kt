package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionEdit
import dev.healthlog.android.models.VisitQuestionRefusal
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.UnsentVisitQuestion
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.localized
import java.util.Collections
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `VisitQuestionRoutesTests.swift`: one request for each edit, the list of the answer taken over, and a refusal that loses no word. */
class VisitQuestionRoutesTests : StoreTest() {
    private val planned = """{"id":"a","text":"A","done":false},{"id":"b","text":"B","done":false}"""
    private fun visit(questions: String, status: String = "PLANNED") =
        """{"id":"v","occurredAt":"2030-01-14T09:30:00.000Z","status":"$status","questions":[$questions]}"""

    private var detail = visit(planned)
    private var write: (String) -> Answer = { Answer(503, """{"data":null,"error":"no"}""") }
    private var isOpen = true
    private val undo = UndoCoordinator()
    private val visits by lazy { VisitsRepository(world.api, outbox = world.outbox) }
    private val replay by lazy {
        OutboxReplayService(
            outbox = world.outbox,
            measurementsRepo = MeasurementsRepository(api = world.api, outbox = world.outbox),
            moodRepo = MoodRepository(api = world.api, outbox = world.outbox),
            medicationsRepo = MedicationsRepository(api = world.api, outbox = world.outbox),
            visitsRepo = visits,
            isFeatureOpen = { it != ServerFeatureKey.encounterQuestions || isOpen },
            currentUserProvider = { "hermetic-user" },
            attemptBackoff = 0.0,
        )
    }

    private suspend fun store(): VisitsStore {
        server.answer = {
            when {
                it.method != "GET" -> write(it.url.encodedPath)
                it.url.encodedPath == "/api/encounters" -> Answer.data("""{"upcoming":[${visit(planned)}],"past":[]}""")
                else -> Answer.data(detail)
            }
        }
        return VisitsStore(visits, undo = undo).apply { load() }
    }

    private fun list(questions: String, status: Int = 200) = Answer(status, """{"data":{"questions":[$questions],"questionsRevision":"r"},"error":null}""")
    private fun writes() = server.asked.filterNot { it.startsWith("GET") }
    private fun keys() = server.requests.filter { it.method != "GET" }.map { it.headers["Idempotency-Key"] }
    private fun texts(questions: List<UnsentVisitQuestion>) = questions.map { (it.edit as VisitQuestionEdit.Add).text }
    private fun VisitsStore.questions() = visit("v")?.questions.orEmpty()

    @Test
    fun `adding, ticking and deleting each have their own request`() {
        val key = IdempotencyKey()
        val add = VisitsRepository.questionRequest("v", VisitQuestionEdit.Add("Can I travel by plane?"), idempotencyKey = key)
        assertEquals(HTTPMethod.post to "/api/encounters/v/questions", add.method to add.path)
        assertEquals("""{"text":"Can I travel by plane?"}""", add.body?.decodeToString())
        assertEquals(key, add.idempotencyKey)
        val tick = VisitsRepository.questionRequest("v", VisitQuestionEdit.Tick("q", done = true))
        assertEquals(HTTPMethod.patch to "/api/encounters/v/questions/q", tick.method to tick.path)
        assertEquals("""{"done":true}""", tick.body?.decodeToString())
        val remove = VisitsRepository.questionRequest("v", VisitQuestionEdit.Remove("q"))
        assertEquals(HTTPMethod.delete to tick.path, remove.method to remove.path)
        assertNull(remove.body)
    }

    @Test
    fun `the refusals are told apart by their code`() {
        fun refusal(status: Int, code: String?) = VisitQuestionRefusal.of(HLError.Server(status, code = code, message = ""))
        assertEquals(VisitQuestionRefusal.locked, refusal(409, "encounter.questions-locked"))
        assertEquals(VisitQuestionRefusal.gone, refusal(404, "encounter.question-not-found"))
        assertEquals(VisitQuestionRefusal.full, refusal(422, "encounter.questions-limit"))
        assertNull(refusal(409, null))
        assertNull(refusal(422, "encounter.questions-invalid"))
    }

    @Test
    fun `what an edit does to the list`() {
        val list = listOf(VisitQuestion(id = "a", text = "A"), VisitQuestion(id = "b", text = "B"))
        fun texts(edit: VisitQuestionEdit) = edit.applied(to = list).map { it.text }
        assertEquals(listOf("A", "B", "C"), texts(VisitQuestionEdit.Add("C")))
        assertEquals(listOf("A", "C", "B"), texts(VisitQuestionEdit.Add("C", done = true, index = 1)))
        assertEquals(listOf("A", "B", "C"), texts(VisitQuestionEdit.Add("C", index = 40)))
        assertEquals(listOf(false, true), VisitQuestionEdit.Tick("b", done = true).applied(to = list).map { it.done })
        assertEquals(listOf("B"), texts(VisitQuestionEdit.Remove("a")))
        assertEquals(list, VisitQuestionEdit.Remove("gone").applied(to = list))
    }

    @Test
    fun `a text is cut at 500 units, never inside a character, and a blank one is none`() {
        assertEquals("Frage?", VisitQuestionsContract.trimmed("  Frage? \n"))
        assertNull(VisitQuestionsContract.trimmed(" \n "))
        assertEquals(500, VisitQuestionsContract.trimmed("x".repeat(5000))?.length)
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
        val cut = checkNotNull(VisitQuestionsContract.trimmed(family.repeat(300)))
        assertTrue(cut.length <= 500)
        assertEquals("", cut.replace(family, ""))
    }

    @Test
    fun `a visit keeps its questions through the cache, and one without the field was not read with them`() {
        val read = decodeJSON<Visit>(visit(planned).encodeToByteArray())
        assertEquals(listOf("a", "b"), read.questions?.map { it.id })
        assertEquals(read.questions, decodeJSON<Visit>(encodeJSON(read)).questions)
        assertNull(decodeJSON<Visit>("""{"id":"a","occurredAt":"2027-01-14T09:30:00.000Z"}""".encodeToByteArray()).questions)
    }

    @Test
    fun `two quick ticks go out one after the other and both stand`() = onMain {
        val store = store()
        val ticked = Collections.synchronizedSet(mutableSetOf<String>())
        write = { path ->
            ticked += path.substringAfterLast('/')
            list(listOf("a", "b").joinToString(",") { """{"id":"$it","text":"${it.uppercase()}","done":${it in ticked}}""" })
        }
        val one = async { store.editQuestions(VisitQuestionEdit.Tick("a", done = true), `for` = "v") }
        val two = async { store.editQuestions(VisitQuestionEdit.Tick("b", done = true), `for` = "v") }
        assertTrue(one.await() && two.await())
        assertEquals(listOf("PATCH /api/encounters/v/questions/a", "PATCH /api/encounters/v/questions/b"), writes())
        assertEquals(listOf(true, true), store.questions().map { it.done })
    }

    @Test
    fun `the answer brings the lines another device added`() = onMain {
        val store = store()
        write = { list("""{"id":"a","text":"A","done":false},{"id":"z","text":"Z","done":false},{"id":"c","text":"C","done":false}""", status = 201) }
        assertTrue(store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v"))
        assertEquals(listOf("a", "z", "c"), store.questions().map { it.id })
    }

    @Test
    fun `a closed visit refuses the question, says why and keeps its words, also after a restart`() = onMain {
        val store = store()
        write = { Answer.refusal(409, "encounter.questions-locked") }
        detail = visit("""{"id":"a","text":"A","done":false}""", status = "DONE")
        assertTrue("kept, so the field may go empty", store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v"))
        assertEquals("DONE", store.visit("v")?.status)
        assertEquals(listOf("A"), store.questions().map { it.text })
        assertEquals(localized("visits.questions.locked"), store.lastError)
        assertEquals(listOf("C"), texts(store.refusedQuestions(`for` = "v")))
        assertTrue("never sent again by itself", world.outbox.snapshot().isEmpty())

        val next = VisitsStore(visits)
        next.refresh("v")
        next.sendAgain(next.refusedQuestions(`for` = "v").single(), `for` = "v")
        assertEquals("one, not two", listOf("C"), texts(next.refusedQuestions(`for` = "v")))
        assertEquals("a judged request is answered the same under its key", 2, keys().toSet().size)
        next.discard(next.refusedQuestions(`for` = "v").single(), `for` = "v")
        assertTrue(next.refusedQuestions(`for` = "v").isEmpty())
        assertTrue(world.outbox.deadLetteredOperations().isEmpty())
    }

    @Test
    fun `without a connection the edits stay on the page and go out in order under their first key`() = onMain {
        val store = store()
        assertTrue(store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v"))
        assertTrue(store.editQuestions(VisitQuestionEdit.Tick("a", done = true), `for` = "v"))
        assertTrue(store.editQuestions(VisitQuestionEdit.Add("D"), `for` = "v"))
        assertNull(store.lastError)
        assertEquals(listOf("A", "B", "C", "D"), store.questions().map { it.text })
        assertEquals(listOf(true, false, false, false), store.questions().map { it.done })
        assertTrue(store.refusedQuestions(`for` = "v").isEmpty())
        val first = keys().toSet()
        server.requests.clear()
        write = { list("""{"id":"a","text":"A","done":true}""") }
        replay.runOnce()
        assertEquals(listOf("POST /api/encounters/v/questions", "PATCH /api/encounters/v/questions/a", "POST /api/encounters/v/questions"), writes())
        assertTrue(first.containsAll(keys()))
        assertTrue(world.outbox.snapshot().isEmpty())
    }

    @Test
    fun `a waiting question the closed visit refuses later is shown again, and its tick is let go`() = onMain {
        val store = store()
        store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v")
        store.editQuestions(VisitQuestionEdit.Tick("a", done = true), `for` = "v")
        write = { Answer.refusal(409, "encounter.questions-locked") }
        detail = visit("""{"id":"a","text":"A","done":false}""", status = "DONE")
        replay.runOnce()
        store.refresh("v")
        assertEquals(listOf(VisitQuestion(id = "a", text = "A")), store.questions())
        assertEquals(listOf("C"), texts(store.refusedQuestions(`for` = "v")))
        assertTrue(world.outbox.snapshot().isEmpty())
        assertEquals(1, world.outbox.deadLetteredOperations().size)
    }

    @Test
    fun `a server without the feature is sent nothing that waits, and nothing is lost until it is back`() = onMain {
        val store = store()
        store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v")
        isOpen = false
        server.requests.clear()
        replay.runOnce()
        assertEquals(emptyList<String>(), writes())
        assertEquals(1, world.outbox.snapshot().size)
        isOpen = true
        write = { list("""{"id":"c","text":"C","done":false}""", status = 201) }
        replay.runOnce()
        assertEquals(listOf("POST /api/encounters/v/questions"), writes())
        assertTrue(world.outbox.snapshot().isEmpty())
    }

    @Test
    fun `a question that arrived although its answer was lost is not shown twice`() = onMain {
        val store = store()
        // Whether it was done, nobody can tell from this one.
        write = { Answer(502, "") }
        assertTrue(store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v"))
        assertEquals(listOf("A", "B", "C"), store.questions().map { it.text })
        detail = visit("""{"id":"c","text":"C","done":false}""")
        store.refresh("v")
        val unconfirmed = visits.unsentQuestions("v").single().mayHaveArrived
        assertEquals(if (unconfirmed) listOf("c") else listOf("c", null), store.questions().map { it.id })
    }

    @Test
    fun `the open page follows the outbox and reads what landed`() = onMain {
        val store = store()
        store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v")
        val page = launch { store.followQuestions(`for` = "v") }
        delay(50)
        write = { list("""{"id":"c","text":"C","done":false}""", status = 201) }
        detail = visit("""{"id":"c","text":"C","done":false}""")
        replay.runOnce()
        withTimeout(5000) { while (store.questions().firstOrNull()?.id != "c") delay(10) }
        assertEquals(listOf("c"), store.questions().map { it.id })
        page.cancelAndJoin()
    }

    @Test
    fun `a page that closes while an edit is on its way leaves it waiting`() = onMain {
        val store = store()
        write = { Thread.sleep(400); Answer(503) }
        val edit = launch { store.editQuestions(VisitQuestionEdit.Add("C"), `for` = "v") }
        withTimeout(5000) { while (writes().isEmpty()) delay(5) }
        edit.cancelAndJoin()
        assertEquals(listOf("A", "B", "C"), store.questions().map { it.text })
        assertEquals(1, world.outbox.snapshot().size)
    }

    @Test
    fun `the field holds no more than the server takes and keeps its words outside the page`() = onMain {
        val store = store()
        store.setQuestionDraft("x".repeat(600), `for` = "v")
        assertEquals(500, store.questionDraft(`for` = "v").length)
        assertEquals("", store.questionDraft(`for` = "other"))
        store.clearOnLogout()
        assertEquals("", store.questionDraft(`for` = "v"))
    }

    @Test
    fun `a deleted question can be put back where it stood`() = onMain {
        val store = store()
        write = { list("""{"id":"b","text":"B","done":false}""") }
        assertTrue(store.editQuestions(VisitQuestionEdit.Remove("a"), `for` = "v"))
        assertEquals(listOf("b"), store.questions().map { it.id })
        assertEquals(localized("visits.questions.deleted"), undo.current?.message)
        write = { list("""{"id":"n","text":"A","done":false},{"id":"b","text":"B","done":false}""", status = 201) }
        undo.current?.undo?.invoke()
        assertEquals("""{"text":"A","done":false,"index":0}""", server.requests.last { it.method == "POST" }.body?.utf8())
        assertEquals(listOf("A", "B"), store.questions().map { it.text })
    }

    @Test
    fun `a removal without a connection keeps the question and says so`() = onMain {
        val store = store()
        assertFalse(store.editQuestions(VisitQuestionEdit.Remove("a"), `for` = "v"))
        assertEquals(listOf("A", "B"), store.questions().map { it.text })
        assertTrue(store.lastError != null)
        assertTrue(world.outbox.snapshot().isEmpty())
    }
}
