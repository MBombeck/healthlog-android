package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.error
import dev.healthlog.android.models.documents.DocumentImportOutcome
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.uploadReturningId

/** What one import did, with the uploads that were refused kept for another try. */
data class DocumentImportReport(val outcome: DocumentImportOutcome, val refused: List<DocumentUploadDraft>, val stored: List<DocumentStoredFile>)

/**
 * Stores every draft one after the other, then says what happened to all of
 * them, the files that never became a draft included.
 */
suspend fun DocumentsStore.importAll(drafts: List<DocumentUploadDraft>, unreadable: Int, onStored: (DocumentStoredFile) -> Unit = {}): DocumentImportReport {
    val stored = mutableListOf<DocumentStoredFile>()
    val refused = mutableListOf<DocumentUploadDraft>()
    val reasons = mutableListOf<DocumentOperationError>()
    for (draft in drafts) {
        uploadReturningId(draft).fold(
            onSuccess = { file ->
                stored += file
                onStored(file)
            },
            onFailure = { error ->
                reasons += error as? DocumentOperationError ?: DocumentOperationError.Upload(DocumentUploadError.Generic(error.toString()))
                refused += draft
            },
        )
    }
    return DocumentImportReport(DocumentImportOutcome(selected = drafts.size + unreadable, uploaded = stored.size, unreadable = unreadable, failures = reasons), refused, stored)
}

// omitted: DocumentDropUpload, dropDestination, hlDropHint, isTargeted, takesDrops: files are dragged onto the vault on an iPad; here they come from the share sheet of another app, DocumentIntake
// omitted: episodeId, isEnabled, isImporting, onFinished, store: of the dropped files, see above
