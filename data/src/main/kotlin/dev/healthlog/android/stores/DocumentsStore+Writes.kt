package dev.healthlog.android.stores

import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.DocumentBulkResponse
import dev.healthlog.android.models.documents.DocumentFactConfirmResult
import dev.healthlog.android.models.documents.DocumentFactDecision
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentPatch
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.documents.DocumentTextExtractRequest
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadDuplicate
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentWriteOutcome
import dev.healthlog.android.models.documents.ExtractedFact
import dev.healthlog.android.models.documents.HLJSONValue
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.confirmFacts
import dev.healthlog.android.repositories.editFact
import dev.healthlog.android.repositories.readLabValues
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

// Everything here is done while the person looks at it, so it says at once
// whether it worked.

// MARK: - Upload

/** Stores one file and says what became of it. That answer counts, not `lastUploadError`, which belongs to the whole page. */
suspend fun DocumentsStore.upload(draft: DocumentUploadDraft): DocumentWriteOutcome = uploadReturningId(draft).fold(
    onSuccess = { DocumentWriteOutcome.Completed(succeeded = 1) },
    onFailure = { DocumentWriteOutcome.Failed(it as? DocumentOperationError ?: classify(it)) },
)

/**
 * The document the file is now: the new one, or the one with the same bytes
 * that was there before. Every failure is a [DocumentOperationError].
 */
suspend fun DocumentsStore.uploadReturningId(draft: DocumentUploadDraft): Result<DocumentStoredFile> {
    val owner = captureWriteOwner() ?: return Result.failure(DocumentOperationError.NotAuthenticated)
    lastUploadError = null
    highlightedDocumentId = null
    uploadingCount += 1
    return try {
        val outcome = uploads?.keeping(draft) { key -> repository.upload(draft, usage = usage, idempotencyKey = key) }
            ?: repository.upload(draft, usage = usage)
        if (!ownsWrite(owner)) return Result.failure(DocumentOperationError.Superseded)
        if (outcome.isDuplicate) highlightedDocumentId = outcome.document.id
        load()
        Result.success(DocumentStoredFile(id = outcome.document.id, isNew = !outcome.isDuplicate))
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (!ownsWrite(owner)) return Result.failure(DocumentOperationError.Superseded)
        if (error is DocumentUploadDuplicate) {
            highlightedDocumentId = error.existingId
            return Result.success(DocumentStoredFile(id = error.existingId, isNew = false))
        }
        val classified = classify(error)
        if (classified == DocumentOperationError.ModuleDisabled) applyError(error)
        lastUploadError = uploadFailure(`for` = error)
        Result.failure(classified)
    } finally {
        // A sign-out sets the count to zero under an upload that still runs.
        if (owner.lease.isCurrent()) uploadingCount = maxOf(0, uploadingCount - 1)
    }
}

private fun classify(error: Throwable): DocumentOperationError = when {
    error is DocumentUploadError -> DocumentOperationError.Upload(error)
    DocumentsRepository.isModuleDisabled(error) -> DocumentOperationError.ModuleDisabled
    error == HLError.Unauthorized -> DocumentOperationError.NotAuthenticated
    else -> DocumentOperationError.Upload(uploadFailure(`for` = error))
}

/** There is always something to say. No page reads the detail. */
private fun uploadFailure(`for`: Throwable): DocumentUploadError =
    `for` as? DocumentUploadError ?: DocumentUploadError.Generic(LogSanitizer.redact(`for`.toString()))

fun DocumentsStore.acknowledgeUploadFeedback() {
    lastUploadError = null
    highlightedDocumentId = null
}

// MARK: - Metadata edit

/** Null when it did not work, and when nobody asks for it any more: the answer would be the last account's. */
suspend fun DocumentsStore.updateMetadata(id: String, patch: DocumentPatch): InboundDocumentDetail? {
    val owner = captureWriteOwner() ?: return null
    lastError = null
    return try {
        val detail = repository.update(id = id, patch)
        if (!ownsWrite(owner)) return null
        replaceDocument(detail.document)
        // Another episode may have a document now.
        refreshUsage()
        detail
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (ownsWrite(owner)) applyError(error)
        null
    }
}

// MARK: - Delete and restore

/**
 * Gone at once, with an offer to take it back. A refusal puts it back, but never
 * into the list of another question. A document the list does not hold (its page
 * was opened from a visit, or a filter hides it) goes just the same; iOS closes
 * its page there and leaves it where it is.
 */
suspend fun DocumentsStore.delete(document: InboundDocument, undoMessage: String) {
    val owner = captureWriteOwner() ?: return
    lastError = null
    val index = documents.indexOfFirst { it.id == document.id }
    val removed = documents.getOrNull(index) ?: document
    documents = documents.filterIndexed { position, _ -> position != index }
    selection = selection - document.id
    undo?.enqueue(message = undoMessage) {
        if (owner.lease.isCurrent()) restore(removed, sessionLease = owner.lease)
    }
    try {
        repository.delete(id = document.id)
        if (ownsWrite(owner)) refreshUsage()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (!owner.lease.isCurrent()) return
        undo?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
        if (!ownsWrite(owner)) return
        if (index >= 0 && documents.none { it.id == removed.id }) {
            documents = documents.toMutableList().apply { add(minOf(index, size), removed) }
        }
        applyError(error)
    }
}

private suspend fun DocumentsStore.restore(document: InboundDocument, sessionLease: AuthenticatedSessionLease) {
    if (!sessionLease.isCurrent()) return
    lastError = null
    try {
        repository.restore(id = document.id)
        sessionLease.requireCurrent()
        load()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (sessionLease.isCurrent()) applyRestoreError(error)
    }
}

private fun DocumentsStore.applyRestoreError(error: Exception) {
    if (DocumentsRepository.isRestoreConflict(error)) lastError = localized("documents.toast.restoreFailed") else applyError(error)
}

/** Throws, so the caller can say why. */
suspend fun DocumentsStore.restore(id: String): Unit = underLease { lease ->
    repository.restore(id = id)
    lease.requireCurrent()
    load()
}

// MARK: - Bulk

/** For everything selected but a deletion, see [bulkDelete]. */
suspend fun DocumentsStore.runBulk(action: DocumentBulkAction, kind: DocumentKind? = null, episodeId: String? = null): DocumentBulkResponse? =
    bulk { ids, _ -> repository.bulk(ids = ids, action = action, kind = kind, episodeId = episodeId) }

/** One offer to take all of them back. */
suspend fun DocumentsStore.bulkDelete(undoMessage: (Int) -> String): DocumentBulkResponse? = bulk { ids, owner ->
    val response = repository.bulk(ids = ids, action = DocumentBulkAction.delete)
    if (!ownsWrite(owner)) return@bulk null
    val okIds = response.results.filter { it.ok }.map { it.id }
    if (okIds.isNotEmpty()) {
        undo?.enqueue(message = undoMessage(okIds.size)) {
            if (owner.lease.isCurrent()) performBulkUndoRestore(ids = okIds, sessionLease = owner.lease)
        }
    }
    response
}

private suspend fun DocumentsStore.bulk(send: suspend (List<String>, DocumentQueryOwner) -> DocumentBulkResponse?): DocumentBulkResponse? {
    val owner = captureWriteOwner() ?: return null
    val ids = selection.toList()
    if (ids.isEmpty()) return null
    lastError = null
    return try {
        val response = send(ids, owner)
        if (response == null || !ownsWrite(owner)) return null
        load()
        if (!ownsWrite(owner)) return null
        applyBulkOutcome(response)
        response
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (ownsWrite(owner)) applyError(error)
        null
    }
}

/** What was done is let go, what was refused stays selected, or nobody would find it again. What was picked meanwhile stays as well. */
private fun DocumentsStore.applyBulkOutcome(response: DocumentBulkResponse) {
    val refused = response.results.filter { !it.ok }.map { it.id }.toSet()
    selection = selection - response.results.filter { it.ok }.map { it.id }.toSet() + refused
    lastError = if (refused.isEmpty()) null else localized("documents.bulk.partialFailure", refused.size)
}

/** Whoever taps "Undo" hears of it when it did not work, also in part. */
private suspend fun DocumentsStore.performBulkUndoRestore(ids: List<String>, sessionLease: AuthenticatedSessionLease) {
    if (!sessionLease.isCurrent()) return
    try {
        val restore = repository.bulk(ids = ids, action = DocumentBulkAction.restore)
        sessionLease.requireCurrent()
        load()
        sessionLease.requireCurrent()
        if (restore.results.any { !it.ok }) lastError = localized("documents.toast.restoreFailed")
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (!sessionLease.isCurrent()) return
        load()
        if (sessionLease.isCurrent()) applyRestoreError(error)
    }
}

// MARK: - Extract

/** Lets a model read the document. Throws, so the page can say why. */
suspend fun DocumentsStore.extract(id: String, text: DocumentTextExtractRequest? = null): InboundDocumentDetail =
    replacing { repository.extract(id = id, text = text) }

/** The same without a model. */
suspend fun DocumentsStore.readLabValues(id: String): InboundDocumentDetail = replacing { repository.readLabValues(id = id) }

private suspend fun DocumentsStore.replacing(read: suspend () -> InboundDocumentDetail): InboundDocumentDetail =
    underLease { read() }.also { replaceDocument(it.document) }

// MARK: - Review of what a document states

// Nothing here decides: both carry what the person entered and chose in the review.

/** The fact as the server holds it from now on. */
suspend fun DocumentsStore.editFact(documentId: String, factId: String, fields: Map<String, HLJSONValue>): ExtractedFact =
    underLease { repository.editFact(documentId = documentId, factId = factId, fields = fields) }

/** Carries out the decisions. The open page of the document reads itself again ([DocumentsStore.factsRevision]), wherever the review was opened from. */
suspend fun DocumentsStore.confirmFacts(documentId: String, decisions: List<DocumentFactDecision>): DocumentFactConfirmResult =
    underLease { repository.confirmFacts(documentId = documentId, decisions = decisions) }.also { factsRevision += 1 }
