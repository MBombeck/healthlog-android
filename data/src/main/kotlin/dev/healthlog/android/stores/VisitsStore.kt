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
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.models.filed
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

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
    private var generation = 0

    val isEmpty: Boolean get() = upcoming.isEmpty() && past.isEmpty()

    /** The visit, with what is filed against it once its page has read it; one outside the list (a procedure of long ago) from that read alone. */
    fun visit(id: String): Visit? {
        val row = upcoming.firstOrNull { it.id == id } ?: past.firstOrNull { it.id == id } ?: procedures.firstOrNull { it.id == id }
        return row?.adopting(details[id]) ?: details[id]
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

    /** What the read of one visit came to. */
    enum class RefreshResult {
        read,

        /** Deleted elsewhere; it has left the list. */
        gone,
        failed,
    }

    /** Reads one visit with everything filed against it. */
    suspend fun refresh(id: String): RefreshResult {
        val started = generation
        return try {
            val visit = repository.detail(id = id)
            if (started != generation) return RefreshResult.failed
            details = details + (id to visit)
            if (all.any { it.id == id }) upsert(visit)
            RefreshResult.read
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation || !VisitsRepository.isVisitNotFound(error)) return RefreshResult.failed
            remove(id)
            RefreshResult.gone
        }
    }

    /**
     * The visit as the server has it now, which is what an edit starts from. The
     * filed records go back as whole lists, so an edit of an older answer would
     * take off what was filed meanwhile. Null when it could not be read.
     */
    suspend fun fresh(id: String): Visit? = if (refresh(id = id) == RefreshResult.read) details[id] else null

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

    /** Replaces the questions of a visit. The list shows the change at once and takes it back when the server refuses it. */
    suspend fun saveQuestions(questions: List<VisitQuestion>, `for`: Visit): Boolean {
        val visit = `for`
        val started = generation
        lastError = null
        replace(visit.copy(questions = questions))
        return try {
            repository.saveQuestions(id = visit.id, questions)
            started == generation
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            replace(visit)
            note(error, fallback = "visits.questions.saveFailed")
            false
        }
    }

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

    /** A changed copy of a visit the store already holds, wherever it stands. */
    private fun replace(visit: Visit) {
        if (details[visit.id] != null) details = details + (visit.id to visit)
        if (all.any { it.id == visit.id }) upsert(visit)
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
            if (VisitsRepository.isVisitNotFound(`for`)) return localized("visits.notFound")
            if (`for`.status == 404 || `for`.status == 422 || `for`.status == 409) return localized(fallback)
        }
        return HLError.userFacingText(`for`)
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
