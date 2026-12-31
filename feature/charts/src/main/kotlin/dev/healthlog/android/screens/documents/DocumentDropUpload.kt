package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.error
import dev.healthlog.android.models.documents.DocumentImportOutcome
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.screens.imaging.PickedFile
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.uploadReturningId
import dev.healthlog.android.util.FileTooLarge
import okio.ByteString

/** What became of the files somebody picked: the uploads, how many could not be read, and which are larger than the server takes. */
internal data class PickedDrafts(
    val drafts: List<DocumentUploadDraft>,
    val unreadable: Int = 0,
    val tooLarge: List<DocumentOperationError.Upload> = emptyList(),
) {
    val selected: Int get() = drafts.size + unreadable + tooLarge.size
    val isEmpty: Boolean get() = selected == 0

    companion object {
        /** Until the server has said how much it takes. */
        private const val fallbackLimit = 64L * 1024 * 1024

        suspend fun of(files: List<PickedFile>, usage: DocumentUsage?, draft: suspend (PickedFile, ByteString) -> DocumentUploadDraft?): PickedDrafts {
            val limit = usage?.maxFileBytes?.takeIf { it > 0 } ?: fallbackLimit
            val drafts = mutableListOf<DocumentUploadDraft>()
            val tooLarge = mutableListOf<DocumentOperationError.Upload>()
            for (file in files) {
                try {
                    file.read(limit)?.let { draft(file, it) }?.let(drafts::add)
                } catch (_: FileTooLarge) {
                    tooLarge += DocumentOperationError.Upload(DocumentUploadError.FileTooLarge(maxFileBytes = limit))
                }
            }
            return PickedDrafts(drafts, unreadable = files.size - drafts.size - tooLarge.size, tooLarge)
        }
    }
}

/** What one import did, with the uploads that were refused kept for another try. */
data class DocumentImportReport(val outcome: DocumentImportOutcome, val refused: List<DocumentUploadDraft>, val stored: List<DocumentStoredFile>)

/**
 * Stores every draft one after the other, then says what happened to all of
 * them, the files that never became a draft included.
 */
internal suspend fun DocumentsStore.importAll(picked: PickedDrafts, onStored: (DocumentStoredFile) -> Unit = {}): DocumentImportReport {
    val stored = mutableListOf<DocumentStoredFile>()
    val refused = mutableListOf<DocumentUploadDraft>()
    val reasons = picked.tooLarge.toMutableList<DocumentOperationError>()
    for (draft in picked.drafts) {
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
    return DocumentImportReport(
        DocumentImportOutcome(selected = picked.selected, uploaded = stored.size, unreadable = picked.unreadable, failures = reasons), refused, stored,
    )
}

// omitted: DocumentDropUpload, dropDestination, hlDropHint, isTargeted, takesDrops: files are dragged onto the vault on an iPad; here they come from the share sheet of another app, DocumentIntake
// omitted: episodeId, isEnabled, isImporting, onFinished, store: of the dropped files, see above
