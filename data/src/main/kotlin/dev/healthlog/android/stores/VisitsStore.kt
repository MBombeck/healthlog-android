package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.TreatmentSeriesRefusal
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitLinks
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionEdit
import dev.healthlog.android.models.VisitQuestionRefusal
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.models.filed
import dev.healthlog.android.repositories.UnsentVisitQuestion
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.limited
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The visits. One request when the page opens, the stored list first, nothing at the start.
 *
 * A new visit and an edit show once the server has them; the form waits and keeps
 * what was typed when it refuses. A deletion goes at once and offers its way back
 * in the undo hint.
 *
 * Reason, outcome and questions are the person's own words. The store is cleared
 * on a sign-out and when another record is selected; an answer that arrives after
 * that is dropped.
 */
class VisitsStore(
    private val repository: VisitsRepository,
    private val undo: UndoCoordinator? = null,
    private val now: () -> Instant = { HLClock.now() },
) : LogoutClearable {
    /** Booked visits still ahead, the soonest first. */
    var upcoming: List<Visit> by mutableStateOf(emptyList())
        private set

    /** Visits whose time has come, the newest first. */
    var past: List<Visit> by mutableStateOf(emptyList())
        private set

    /** The procedures that took place, the newest first; read when their page opens. */
    var procedures: List<Visit> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set

    /** The sentence of the last failed read or write. */
    var lastError: String? by mutableStateOf(null)
        private set

    /** The server has no visits to give (404), or the grant does not reach them (403): the area is not offered, and nothing went wrong. */
    var isRouteMissing by mutableStateOf(false)
        private set

    /** The visits read one by one, with everything filed against them. */
    private var details: Map<String, Visit> by mutableStateOf(emptyMap())

    /** Edits of a visit's questions the server has not answered yet, the oldest first. The page shows them on top of what the server said. */
    private var questionEdits: Map<String, List<PendingQuestionEdit>> by mutableStateOf(emptyMap())

    /** The edits of one visit go out one after another. */
    private val questionTurns = mutableMapOf<String, Mutex>()

    /** The edits that so far stand on this phone alone: waiting for the server, or set aside because it refused them. */
    private var unsentQuestions: Map<String, List<UnsentVisitQuestion>> by mutableStateOf(emptyMap())

    /** What stands in the field of each visit. Kept here and not in the page, so a half typed question outlives it. */
    private var questionDrafts: Map<String, String> by mutableStateOf(emptyMap())
    private var generation = 0

    val isEmpty: Boolean get() = upcoming.isEmpty() && past.isEmpty()

    /** The visit, with what is filed against it once its page has read it; one outside the list (a procedure of long ago) from that read alone. */
    fun visit(id: String): Visit? {
        val row = upcoming.firstOrNull { it.id == id } ?: past.firstOrNull { it.id == id } ?: procedures.firstOrNull { it.id == id }
        val visit = row?.adopting(details[id]) ?: details[id] ?: return null
        val confirmed = visit.questions ?: return visit
        val waiting = unsentQuestions[id].orEmpty().filter { !it.isSetAside && !it.hasArrived(confirmed) }.map { it.edit }
        val onTheWay = questionEdits[id].orEmpty().map { it.edit }
        return visit.copy(questions = (waiting + onTheWay).fold(confirmed) { list, edit -> edit.applied(to = list) })
    }

    /** Every visit in the order of the list: ahead, then past. */
    val all: List<Visit> get() = upcoming + past

    // MARK: - Read

    suspend fun load(forceRevalidate: Boolean = false) {
        if (isLoading) return
        val started = generation
        isLoading = true
        try {
            val list = repository.list(forceRevalidate = forceRevalidate)
            if (started != generation) return
            apply(list.upcoming + list.past)
            hasLoaded = true
            isRouteMissing = false
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return
            if (VisitsRepository.isRouteMissing(error)) {
                upcoming = emptyList()
                past = emptyList()
                isRouteMissing = true
                hasLoaded = true
                lastError = null
                return
            }
            HLLog.ui.error("Visits request failed: ${error::class.simpleName}")
            lastError = HLError.userFacingText(error)
        } finally {
            if (started == generation) isLoading = false
        }
    }

    /** Reads one visit with everything filed against it. */
    suspend fun refresh(id: String): RecordRefreshResult {
        val started = generation
        return try {
            val visit = repository.detail(id = id)
            val unsent = repository.unsentQuestions(visit = id)
            if (started != generation) return RecordRefreshResult.failed
            details = details + (id to visit)
            unsentQuestions = unsentQuestions + (id to unsent)
            if (all.any { it.id == id }) upsert(visit)
            RecordRefreshResult.read
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation || !VisitsRepository.isVisitNotFound(error)) return RecordRefreshResult.failed
            remove(id)
            RecordRefreshResult.gone
        }
    }

    /**
     * The visit as the server has it now, which is what an edit starts from. The
     * filed records go back as whole lists, so an edit of an older answer would
     * take off what was filed meanwhile. Null when it could not be read.
     */
    suspend fun fresh(id: String): Visit? = if (refresh(id = id) == RecordRefreshResult.read) details[id] else null

    /** False when the history could not be read. */
    suspend fun loadProcedures(): Boolean {
        val started = generation
        val fetched = tryOrNull { repository.procedures() }
        if (fetched == null || started != generation) return false
        procedures = fetched
        return true
    }

    /** The visits a record of that day may belong to; none when the server cannot say. */
    suspend fun suggestions(anchor: Instant): VisitSuggestions = tryOrNull { repository.suggestions(anchor = anchor) } ?: VisitSuggestions.none

    // MARK: - Writes

    /**
     * Files a visit. Null when nothing was saved. The answer names no links: what
     * went out is what stands. [CreateAttempt.filed] tells whether that was [body]
     * or an earlier try whose answer was lost.
     */
    suspend fun create(body: VisitCreate, attempt: CreateAttempt<VisitCreate>): Visit? = write("visit.form.saveFailed") { repository ->
        val visit = attempt.send(body) { sent, key -> repository.create(sent, idempotencyKey = key) }
        visit.copy(links = VisitLinks.filed(attempt.filed ?: body))
    }

    /** Sends what changed. Without a change there is no request, and what an earlier try failed on is settled then. */
    suspend fun update(visit: Visit, patch: VisitPatch): Visit? {
        if (patch.isEmpty) {
            lastError = null
            return visit
        }
        return write("visit.form.saveFailed", editing = visit.id) { it.update(id = visit.id, patch) }
    }

    /**
     * Sends one edit of a visit's questions. The page shows it at once. Without a
     * connection an addition or a tick waits in the outbox and stays on the page.
     *
     * False: nothing was done and nothing is kept, so the caller still has to hold
     * the text. An addition the server refused answers true, for it is kept, see
     * [refusedQuestions]; [lastError] says why.
     */
    suspend fun editQuestions(edit: VisitQuestionEdit, `for`: String): Boolean {
        val id = `for`
        lastError = null
        val pending = PendingQuestionEdit(edit)
        questionEdits = questionEdits + (id to questionEdits[id].orEmpty() + pending)
        val started = generation
        return try {
            questionTurns.getOrPut(id) { Mutex() }.withLock { send(pending, id, started) }
        } catch (cancellation: CancellationException) {
            // The page went. What was stored goes out by itself, and the next page has to show it.
            withContext(NonCancellable) {
                val unsent = repository.unsentQuestions(visit = id)
                if (started == generation) {
                    settle(pending, id)
                    unsentQuestions = unsentQuestions + (id to unsent)
                }
            }
            throw cancellation
        }
    }

    private suspend fun send(pending: PendingQuestionEdit, id: String, started: Int): Boolean {
        if (started != generation) return false
        try {
            val before = confirmedQuestions(id)
            val list = repository.editQuestions(id = id, pending.edit)
            if (started != generation) return false
            settle(pending, id)
            adopt(list, id)
            offerWayBack(pending.edit, before, id)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val unsent = repository.unsentQuestions(visit = id)
            if (started != generation) return false
            settle(pending, id)
            unsentQuestions = unsentQuestions + (id to unsent)
            if (isKept(pending.edit, after = error)) return true
            // What stands on the server decides what the page shows next.
            if (VisitsRepository.isVisitNotFound(error) || VisitQuestionRefusal.of(error) != null) refresh(id)
            if (started != generation) return false
            note(error, fallback = "visits.questions.saveFailed")
            return pending.edit is VisitQuestionEdit.Add && unsent.any { it.isSetAside && it.edit == pending.edit }
        }
    }

    /** Whether the edit waits in the outbox and goes out by itself. */
    private fun isKept(edit: VisitQuestionEdit, after: Exception): Boolean =
        edit !is VisitQuestionEdit.Remove && repository.keepsQuestions && (after as? HLError)?.shouldPersistToOutbox == true

    /** Files medications against a visit and takes others off, after the visit itself is saved. */
    suspend fun linkMedications(added: List<String>, removing: List<String>, `for`: String): Boolean {
        if (added.isEmpty() && removing.isEmpty()) return true
        return link(`for`, kind = RelatedLink.Kind.medication, adding = added, removing = removing)
    }

    /** Files a document against a visit. */
    suspend fun linkDocument(documentID: String, to: String): Boolean =
        link(to, kind = RelatedLink.Kind.document, adding = listOf(documentID), removing = emptyList())

    private suspend fun link(id: String, kind: RelatedLink.Kind, adding: List<String>, removing: List<String>): Boolean {
        val started = generation
        lastError = null
        return try {
            repository.link(id = id, kind = kind, ids = adding)
            repository.link(id = id, kind = kind, ids = removing, isLinked = false)
            started == generation
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            note(error, fallback = "visits.linkFailed")
            false
        }
    }

    /**
     * Deletes at once: the row goes and comes back when the server refuses. Once
     * the server has deleted it, the undo hint offers the way back; not before, so
     * an undo can never overtake the deletion. A visit that is gone already counts
     * as deleted and has nothing to restore.
     */
    suspend fun delete(visit: Visit): Boolean {
        val started = generation
        lastError = null
        val before = Before(upcoming, past, procedures, details)
        remove(visit.id)
        try {
            repository.delete(id = visit.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            if (VisitsRepository.isVisitNotFound(error)) return true
            upcoming = before.upcoming
            past = before.past
            procedures = before.procedures
            details = before.details
            note(error, fallback = "visits.deleteFailed")
            return false
        }
        if (started != generation) return false
        undo?.enqueue(message = localized("visits.deleted")) { restore(visit, generation = started) }
        return true
    }

    private class Before(val upcoming: List<Visit>, val past: List<Visit>, val procedures: List<Visit>, val details: Map<String, Visit>)

    /** The undo of a deletion: the same visit, with everything filed against it. */
    private suspend fun restore(visit: Visit, generation: Int) {
        if (generation != this.generation) return
        lastError = null
        try {
            val restored = repository.restore(id = visit.id)
            if (generation == this.generation) upsert(restored)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (generation == this.generation) note(error, fallback = "visits.restoreFailed")
        }
    }

    /** One write that answers with the visit. An edited visit gone meanwhile leaves the list. */
    private suspend fun write(fallback: String, editing: String? = null, send: suspend (VisitsRepository) -> Visit): Visit? {
        val started = generation
        lastError = null
        return try {
            val saved = send(repository)
            if (started != generation) return null
            details = details + (saved.id to saved.adopting(details[saved.id]))
            // From a treatment series the list may not be read yet; one row alone would pass for the whole of it.
            if (hasLoaded) upsert(saved)
            saved
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return null
            if (editing != null && VisitsRepository.isVisitNotFound(error)) remove(editing)
            note(error, fallback = fallback)
            null
        }
    }

    fun clearError() {
        lastError = null
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        generation += 1
        upcoming = emptyList()
        past = emptyList()
        procedures = emptyList()
        details = emptyMap()
        questionEdits = emptyMap()
        questionTurns.clear()
        unsentQuestions = emptyMap()
        questionDrafts = emptyMap()
        isLoading = false
        hasLoaded = false
        lastError = null
        isRouteMissing = false
    }

    // MARK: - Helpers

    private fun apply(visits: List<Visit>) {
        val split = split(visits, now = now())
        upcoming = split.first
        past = split.second
    }

    private fun upsert(visit: Visit) {
        apply(listOf(visit) + all.filter { it.id != visit.id })
        procedures = procedures.map { if (it.id == visit.id) visit else it }
    }

    private fun remove(id: String) {
        apply(all.filter { it.id != id })
        procedures = procedures.filter { it.id != id }
        details = details - id
    }

    private fun note(error: Exception, fallback: String) {
        HLLog.ui.error("Visit write failed: ${error::class.simpleName}")
        lastError = VisitErrorWording.sentence(error, fallback = fallback)
    }

    // MARK: - Questions kept on this phone

    /** The questions the server did not take, the oldest first. Their words stand nowhere else. */
    fun refusedQuestions(`for`: String): List<UnsentVisitQuestion> {
        val confirmed = confirmedQuestions(`for`)
        return unsentQuestions[`for`].orEmpty().filter { it.isSetAside && it.edit is VisitQuestionEdit.Add && !it.hasArrived(confirmed) }
    }

    /** Sends a refused question once more, as a new request: under its old key the server repeats the refusal for a day. The kept one goes once the new one is stored. */
    suspend fun sendAgain(question: UnsentVisitQuestion, `for`: String) {
        val edit = question.edit as? VisitQuestionEdit.Add ?: return
        if (editQuestions(VisitQuestionEdit.Add(text = edit.text, done = edit.done), `for`)) drop(question, `for`)
    }

    /** Deletes a refused question. The hint puts it back as a new request. */
    suspend fun discard(question: UnsentVisitQuestion, `for`: String) {
        val edit = question.edit as? VisitQuestionEdit.Add ?: return
        val started = generation
        drop(question, `for`)
        if (started != generation) return
        undo?.enqueue(message = localized("visits.questions.deleted")) {
            restoreQuestion(VisitQuestionEdit.Add(text = edit.text, done = edit.done), `for`, started)
        }
    }

    private suspend fun drop(question: UnsentVisitQuestion, id: String) {
        val started = generation
        tryOrNull { repository.discardUnsent(question.id) }
        val unsent = repository.unsentQuestions(visit = id)
        if (started == generation) unsentQuestions = unsentQuestions + (id to unsent)
    }

    /** Follows the outbox while the visit is on screen: once a waiting edit has left it, the list is read from the server again. */
    suspend fun followQuestions(`for`: String) {
        val id = `for`
        repository.outboxChanges?.collect {
            val started = generation
            val unsent = repository.unsentQuestions(visit = id)
            if (started != generation) return@collect
            val known = unsent.map { it.id }.toSet()
            if (unsentQuestions[id].orEmpty().any { !it.isSetAside && it.id !in known }) refresh(id)
            if (started == generation) unsentQuestions = unsentQuestions + (id to unsent)
        }
    }

    fun questionDraft(`for`: String): String = questionDrafts[`for`].orEmpty()

    /** Takes no more than the server does, so nothing is cut later unseen. */
    fun setQuestionDraft(text: String, `for`: String) {
        questionDrafts = if (text.isEmpty()) questionDrafts - `for` else questionDrafts + (`for` to text.limited(toUTF16 = VisitQuestionsContract.textLimit))
    }

    private fun confirmedQuestions(id: String): List<VisitQuestion> = (details[id] ?: all.firstOrNull { it.id == id })?.questions.orEmpty()

    private fun settle(pending: PendingQuestionEdit, id: String) {
        questionEdits = questionEdits + (id to questionEdits[id].orEmpty().filter { it !== pending })
    }

    /** The server's list, wherever the store holds the visit. */
    private fun adopt(questions: List<VisitQuestion>, id: String) {
        details[id]?.let { details = details + (id to it.copy(questions = questions)) }
        all.firstOrNull { it.id == id }?.let { upsert(it.copy(questions = questions)) }
    }

    /** A removed question can be put back where it stood. */
    private fun offerWayBack(of: VisitQuestionEdit, `in`: List<VisitQuestion>, id: String) {
        if (of !is VisitQuestionEdit.Remove) return
        val at = `in`.indexOfFirst { it.id == of.id }
        if (at < 0) return
        val back = VisitQuestionEdit.Add(text = `in`[at].text, done = `in`[at].done, index = at)
        val started = generation
        undo?.enqueue(message = localized("visits.questions.deleted")) { restoreQuestion(back, id, started) }
    }

    private suspend fun restoreQuestion(edit: VisitQuestionEdit, id: String, generation: Int) {
        if (generation == this.generation) editQuestions(edit, `for` = id)
    }

    /** An edit of a visit's questions on its way to the server. */
    private class PendingQuestionEdit(val edit: VisitQuestionEdit)

    companion object {
        /**
         * Splits at [now], so a stored answer from yesterday does not keep this
         * morning's visit ahead: ahead the soonest first, the rest the newest first;
         * the same instant by the id, so the order never flickers. A row the server
         * sent twice is kept once.
         */
        fun split(visits: List<Visit>, now: Instant): Pair<List<Visit>, List<Visit>> {
            val order = compareBy<Visit>({ it.occurredAt }, { it.id })
            val (ahead, past) = visits.distinctBy { it.id }.partition { it.occurredAt > now }
            return ahead.sortedWith(order) to past.sortedWith(order.reversed())
        }
    }
}

/** What a visit write that failed says. */
object VisitErrorWording {
    /** The refusals of the server by name: a series, a doctor or a visit that is gone, a field it would not take. [fallback] is a key of the texts. */
    fun sentence(`for`: Exception, fallback: String): String {
        if (TreatmentSeriesRefusal.isSeriesNotFound(`for`)) return localized("series.notFound")
        if (`for` is HLError.Server) {
            if (`for`.code == "encounter.practitioner-not-found") return localized("practitioners.notFound")
            VisitQuestionRefusal.of(`for`)?.let { return sentence(it) }
            if (VisitsRepository.isVisitNotFound(`for`)) return localized("visits.notFound")
            if (`for`.status == 404 || `for`.status == 422 || `for`.status == 409) return localized(fallback)
        }
        return HLError.userFacingText(`for`)
    }

    private fun sentence(`for`: VisitQuestionRefusal): String = when (`for`) {
        VisitQuestionRefusal.locked -> localized("visits.questions.locked")
        VisitQuestionRefusal.gone -> localized("visits.questions.gone")
        VisitQuestionRefusal.full -> localized("visits.questions.full")
    }
}

/** Whether the visits are offered at all: not on a server older than the route, and not once it answered 404 or 403. An unknown version offers them. */
object VisitsAvailability {
    const val minimumServerVersion = "1.37.2"

    fun isAvailable(serverVersion: String?, routeMissing: Boolean): Boolean {
        if (routeMissing) return false
        return serverVersion == null || ServerVersionInfo(serverVersion).isAtLeast(minimumServerVersion)
    }
}
// omitted: writesAllowed: the demonstration that ships inside the iPhone app; this app has none
// omitted: seedForTesting: the tests answer the requests
