package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.documents.DocumentFactConfirmResult
import dev.healthlog.android.models.documents.DocumentFactDecision
import dev.healthlog.android.models.documents.ExtractedFactStatus
import dev.healthlog.android.models.documents.ExtractedFactType
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.filesUndatedByDocument
import dev.healthlog.android.screens.labs.matching
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/**
 * The review of what a document states: the facts still waiting, each with the
 * person's decision, and the one confirm that carries them out. Until then
 * nothing is written anywhere, and no model is asked.
 */
class DocumentFactsReviewStore(
    val documentId: String,
    private val documents: DocumentsStore,
    private val markers: () -> List<BiomarkerDTO> = { emptyList() },
    private val labs: () -> List<LabResultDTO> = { emptyList() },
    private val loadLabs: suspend () -> Unit = {},
    private val filesUndatedByDocument: Boolean = DocumentsRepository.filesUndatedByDocument(),
) {
    enum class Phase { loading, ready, failed }

    var phase by mutableStateOf(Phase.loading)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var rows: List<DocumentFactDraft> by mutableStateOf(emptyList())
        private set

    /** Said when the confirm itself did not go through. */
    var message: String? by mutableStateOf(null)
        private set

    /** What the last confirm wrote (`labResult`, `illnessEpisode`, `medication`), for the lists that show it. */
    var writtenRecords: Set<String> by mutableStateOf(emptySet())
        private set

    /** The lab values the person keeps, with the ones this review added. */
    private var kept: List<LabReadingKey> by mutableStateOf(emptyList())

    val isDirty: Boolean get() = rows.any { it.isTouched }

    /** Something is decided, and everything taken over is complete. */
    val canConfirm: Boolean
        get() = phase == Phase.ready && rows.any { it.decision != DocumentFactDraft.Decision.later } &&
            rows.none { it.decision == DocumentFactDraft.Decision.approve && it.missing != null }

    fun change(id: String, change: (DocumentFactDraft) -> DocumentFactDraft) {
        rows = rows.map { if (it.id == id) change(it) else it }
    }

    fun marker(id: String?): BiomarkerDTO? = if (id == null) null else markers().firstOrNull { it.id == id }

    /** The markers to choose from, the server's suggestions for [for] first. */
    fun markers(`for`: DocumentFactDraft, matching: String): List<BiomarkerDTO> {
        val suggested = `for`.fact.suggestions.map { it.biomarkerId }.toSet()
        val (first, rest) = markers().matching(matching).partition { it.id in suggested }
        return first + rest
    }

    private fun mixesSamples(name: String, markerId: String?): Boolean = marker(markerId)?.let { mixesSpecimens(PrintedAnalyte(name), it) } == true

    /** The lab values that are kept already, or stand further up in this document: the rule of the lab scan, see [LabReadingKey]. */
    val repeatedIDs: Set<String>
        get() {
            val known = kept.toMutableList()
            val repeated = mutableSetOf<String>()
            for (row in rows) {
                if (row.fact.factType != ExtractedFactType.observation) continue
                val key = row.readingKey
                if (known.any { key.isSameReading(it) }) repeated += row.id
                if (row.decision != DocumentFactDraft.Decision.reject) known += key
            }
            return repeated
        }

    // MARK: - Load

    /** Reads the facts fresh, so what was decided elsewhere is not offered, and the lab values with them, so a value kept already is recognised. */
    suspend fun load() {
        phase = Phase.loading
        try {
            val detail = documents.detail(documentId)
            if (InboundDocumentDetail.pendingFacts(detail.facts).any { it.factType == ExtractedFactType.observation }) loadLabs()
            kept = labs().mapNotNull { LabReadingKey.of(it) }
            show(detail)
            phase = Phase.ready
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            phase = Phase.failed
        }
    }

    /** Lists what the server still holds as pending. A fact that is on the list already keeps what the person entered and decided. */
    private fun show(detail: InboundDocumentDetail) {
        val day = detail.document.reportDate ?: detail.document.documentDate
        val listed = rows.associateBy { it.id }
        rows = InboundDocumentDetail.pendingFacts(detail.facts).map { fact ->
            listed[fact.id]?.rebased(on = fact) ?: DocumentFactDraft.of(
                fact = fact,
                documentDay = day,
                mixesSamples = mixesSamples(fact.summaryLabel.orEmpty(), fact.biomarkerId),
                filesUndatedByDocument = filesUndatedByDocument,
            )
        }
        val repeated = repeatedIDs
        rows = rows.map { if (it.id !in listed && it.id in repeated) it.startingOpen() else it }
    }

    // MARK: - Confirm

    /**
     * Corrects what the person changed, then sends every decision at once. True
     * when all of it is carried out; a fact that did not go stays, with its reason,
     * and so does everything left open.
     *
     * An answer that does not come says nothing about what the server did, so the
     * document is read again before anything is called "not saved": a value that
     * arrived must not be entered a second time.
     */
    suspend fun confirm(): Boolean {
        if (!canConfirm || isSaving) return false
        isSaving = true
        try {
            message = null
            writtenRecords = emptySet()
            val decided = rows.filter { it.decision != DocumentFactDraft.Decision.later }.map { it.id }
            decided.forEach { note(null, on = it) }
            val carriedOut = try {
                send(decided)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                message = localized("documents.review.confirmFailed")
                try {
                    reread()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    emptySet()
                }
            }
            if (!carriedOut.containsAll(decided)) {
                // Facts that are gone without a decision: the document was read anew elsewhere, and the list now shows what it says today.
                if (rows.none { it.failure != null }) message = localized("documents.review.confirmFailed")
                return false
            }
            message = null
            return true
        } finally {
            isSaving = false
        }
    }

    /** Sends the corrections and the decisions about [ids], and names the ones that are carried out. */
    private suspend fun send(ids: List<String>): Set<String> {
        val decisions = mutableListOf<DocumentFactDecision>()
        var isStale = false
        for (id in ids) {
            when (saveCorrection(id)) {
                Correction.saved -> decision(id)?.let { decisions += it }
                Correction.refused -> note(DocumentFactDraft.Failure.notSaved, on = id)
                Correction.superseded -> isStale = true
            }
        }
        var carriedOut = emptySet<String>()
        if (decisions.isNotEmpty()) {
            val result = documents.confirmFacts(documentId = documentId, decisions = decisions)
            carriedOut = settle(result)
            // What became of a fact the answer does not name, only the document says.
            val answered = result.answeredIDs
            isStale = isStale || decisions.any { it.factId !in answered }
        }
        return if (isStale) carriedOut + reread() else carriedOut
    }

    private fun decision(about: String): DocumentFactDecision? = rows.firstOrNull { it.id == about }?.let { row ->
        row.wireDecision(joinsSamples = mixesSamples(row.fields.name, row.fields.biomarkerId))
    }

    private enum class Correction {
        saved,

        /** The server does not take the values; the other facts can still go. */
        refused,

        /** The fact was decided before (409) or is gone (404). */
        superseded,
    }

    /** Only an answer about this very fact is held against it; a lost connection or a closed session ends the whole confirm. */
    private suspend fun saveCorrection(of: String): Correction {
        val row = rows.firstOrNull { it.id == of }?.takeIf { it.decision == DocumentFactDraft.Decision.approve } ?: return Correction.saved
        val fields = row.correction ?: return Correction.saved
        return try {
            val saved = documents.editFact(documentId = documentId, factId = of, fields = fields)
            change(of) { it.rebased(on = saved) }
            Correction.saved
        } catch (error: HLError.Server) {
            when (error.status) {
                404, 409 -> Correction.superseded
                400, 422 -> Correction.refused
                else -> throw error
            }
        }
    }

    /** Takes every decision that was carried out off the list and names them; what was refused stays with its reason. */
    private fun settle(result: DocumentFactConfirmResult): Set<String> {
        result.failed.distinctBy { it.factId }.forEach { note(DocumentFactDraft.Failure.of(reason = it.reason), on = it.factId) }
        result.needsReview.forEach { note(DocumentFactDraft.Failure.notSaved, on = it) }
        noteWritten(result.approved.associate { it.factId to it.recordType })
        val carriedOut = result.approved.map { it.factId }.toSet() + result.rejected
        rows = rows.filter { it.id !in carriedOut }
        return carriedOut
    }

    /** Reads the document again and names the facts that are decided there, by an answer that got lost or on another device. The rest keeps what the person entered. */
    private suspend fun reread(): Set<String> {
        val detail = documents.detail(documentId)
        val decided = detail.facts.filter { it.status != ExtractedFactStatus.pending }
        noteWritten(decided.mapNotNull { fact -> fact.committedRecordType?.let { fact.id to it } }.toMap())
        // The page behind the review still shows them as open.
        if (rows.any { row -> decided.any { it.id == row.id } }) documents.factsRevision += 1
        show(detail)
        return decided.map { it.id }.toSet()
    }

    /** Remembers what became of the listed facts, by the record each one turned into, before they leave the list. */
    private fun noteWritten(records: Map<String, String>) {
        for (row in rows) {
            writtenRecords = writtenRecords + (records[row.id] ?: continue)
            if (row.fact.factType == ExtractedFactType.observation) kept = kept + row.readingKey
        }
    }

    private fun note(failure: DocumentFactDraft.Failure?, on: String) = change(on) { it.copy(failure = failure) }
}
