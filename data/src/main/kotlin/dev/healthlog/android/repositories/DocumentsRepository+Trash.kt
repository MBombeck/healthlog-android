package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.documents.DeletedDocumentList
import dev.healthlog.android.models.documents.DocumentPurgeResult
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

/** Why a document was not brought back, or not removed for good. */
enum class DocumentTrashRefusal {
    /** The same one is in the vault again. */
    duplicateExists,

    /** Removed for good already. */
    gone,

    /** Brought back meanwhile. */
    notDeleted,
    notFound,
}

/** The newest deletion first, 200 at most. Refused in the record of someone else. */
suspend fun DocumentsRepository.deletedDocuments(): ListPage<DeletedDocumentList> =
    api.listPage(APIRequest.get<DeletedDocumentList>("/api/documents/inbound/deleted"))

/** Now, and not only when the time to bring it back is over. */
suspend fun DocumentsRepository.purge(id: String): Boolean =
    api.send(APIRequest.post<DocumentPurgeResult, _>("/api/documents/inbound/$id/purge", EmptyPayload())).purged

/** Null for every other error. A 409 without a known code means what is left for that write. */
internal fun DocumentsRepository.Companion.trashRefusal(error: Throwable, purging: Boolean): DocumentTrashRefusal? {
    if (error !is HLError.Server) return null
    return when {
        error.status == 404 -> DocumentTrashRefusal.notFound
        error.status != 409 -> null
        error.code == "documents.inbound.restoreDuplicate" -> DocumentTrashRefusal.duplicateExists
        error.code == "documents.inbound.restoreGone" -> DocumentTrashRefusal.gone
        error.code == "documents.inbound.notDeleted" -> DocumentTrashRefusal.notDeleted
        purging -> DocumentTrashRefusal.notDeleted
        else -> DocumentTrashRefusal.gone
    }
}
