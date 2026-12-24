package dev.healthlog.android.models.documents

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Deleted, and still to be had back. Never with its file. */
@Serializable(with = DeletedDocument.Serializer::class)
data class DeletedDocument(
    val id: String,
    val kind: DocumentKind = DocumentKind.other,
    val title: String? = null,
    val filename: String? = null,
    val deletedAt: String? = null,
    /** From then on it is gone for good. */
    val purgeAt: String? = null,
) {
    val resolvedTitle: String?
        get() = title?.ifEmpty { null } ?: filename?.ifEmpty { null }

    internal object Serializer : HandWrittenCodable<DeletedDocument>("DeletedDocument") {
        override fun init(c: KeyedDecodingContainer) = DeletedDocument(
            id = c.decode<String>("id"),
            kind = tryOrNull { c.decodeIfPresent<DocumentKind>("kind") } ?: DocumentKind.other,
            title = tryOrNull { c.decodeIfPresent<String>("title") },
            filename = tryOrNull { c.decodeIfPresent<String>("filename") },
            deletedAt = tryOrNull { c.decodeIfPresent<String>("deletedAt") },
            purgeAt = tryOrNull { c.decodeIfPresent<String>("purgeAt") },
        )
    }
}

/** `GET /api/documents/inbound/deleted`. At most 200, which its `meta` says. */
@Serializable(with = DeletedDocumentList.Serializer::class)
data class DeletedDocumentList(val documents: List<DeletedDocument>, val graceDays: Int? = null) {
    internal object Serializer : HandWrittenCodable<DeletedDocumentList>("DeletedDocumentList") {
        override fun init(c: KeyedDecodingContainer) = DeletedDocumentList(
            documents = tryOrNull { c.decodeLossyArray<DeletedDocument>("documents") }.orEmpty(),
            graceDays = tryOrNull { c.decodeIfPresent<Int>("graceDays") },
        )
    }
}

/** `POST /api/documents/inbound/{id}/purge` */
@Serializable(with = DocumentPurgeResult.Serializer::class)
data class DocumentPurgeResult(val id: String?, val purged: Boolean) {
    internal object Serializer : HandWrittenCodable<DocumentPurgeResult>("DocumentPurgeResult") {
        override fun init(c: KeyedDecodingContainer) = DocumentPurgeResult(
            id = tryOrNull { c.decodeIfPresent<String>("id") },
            purged = tryOrNull { c.decodeIfPresent<Boolean>("purged") } ?: false,
        )
    }
}

// omitted: Lossy: `decodeLossyArray` skips what it cannot read
