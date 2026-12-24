package dev.healthlog.android.models.documents

import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okio.ByteString

/**
 * `PATCH /api/documents/inbound/{id}`. Only what is named goes out; a title or
 * a date named as null is cleared.
 */
@Serializable(with = DocumentPatch.Serializer::class)
data class DocumentPatch(val fields: List<Field>) {
    sealed interface Field {
        data class Title(val value: String?) : Field
        data class Kind(val value: DocumentKind) : Field
        data class DocumentDate(val value: String?) : Field

        /** The whole set, at most 20. */
        data class EpisodeIds(val value: List<String>) : Field
    }

    internal object Serializer : HandWrittenCodable<DocumentPatch>("DocumentPatch") {
        override fun init(c: KeyedDecodingContainer): DocumentPatch = throw SerializationException("DocumentPatch is only written")

        override fun encode(value: DocumentPatch, c: KeyedEncodingContainer) {
            for (field in value.fields) {
                when (field) {
                    is Field.Title -> field.value?.let { c.encode(it, "title") } ?: c.encodeNil("title")
                    is Field.Kind -> c.encode(field.value.rawValue, "kind")
                    is Field.DocumentDate -> field.value?.let { c.encode(it, "documentDate") } ?: c.encodeNil("documentDate")
                    is Field.EpisodeIds -> c.encode(field.value, "episodeIds")
                }
            }
        }
    }

    companion object {
        fun title(value: String?): DocumentPatch = DocumentPatch(listOf(Field.Title(value)))
        fun kind(value: DocumentKind): DocumentPatch = DocumentPatch(listOf(Field.Kind(value)))
        fun documentDate(value: String?): DocumentPatch = DocumentPatch(listOf(Field.DocumentDate(value)))
        fun episodeIds(value: List<String>): DocumentPatch = DocumentPatch(listOf(Field.EpisodeIds(value)))
    }
}

enum class DocumentBulkAction(override val rawValue: String) : RawRepresentable {
    setKind("setKind"),
    linkEpisode("linkEpisode"),
    unlinkEpisode("unlinkEpisode"),
    delete("delete"),
    restore("restore"),
}

/** `POST /api/documents/inbound/bulk`. The kind belongs to `setKind`, the episode to the two links. */
@Serializable(with = DocumentBulkRequest.Serializer::class)
data class DocumentBulkRequest(
    val ids: List<String>,
    val action: DocumentBulkAction,
    val kind: DocumentKind? = null,
    val episodeId: String? = null,
) {
    internal object Serializer : HandWrittenCodable<DocumentBulkRequest>("DocumentBulkRequest") {
        override fun init(c: KeyedDecodingContainer): DocumentBulkRequest = throw SerializationException("DocumentBulkRequest is only written")

        override fun encode(value: DocumentBulkRequest, c: KeyedEncodingContainer) {
            c.encode(value.ids, "ids")
            c.encode(value.action.rawValue, "action")
            c.encodeIfPresent(value.kind?.rawValue, "kind")
            c.encodeIfPresent(value.episodeId, "episodeId")
        }
    }

    companion object {
        /** More at once are refused. */
        const val maxIds = 100
    }
}

/** One answer per document: some may fail while the others go through. */
@Serializable(with = DocumentBulkResponse.Serializer::class)
data class DocumentBulkResponse(val results: List<Result>) {
    /** [error]: `notFound`, or `conflict` when the same document is there again. */
    @Serializable(with = Result.Serializer::class)
    data class Result(val id: String, val ok: Boolean, val error: String?) {
        internal object Serializer : HandWrittenCodable<Result>("DocumentBulkResponse.Result") {
            override fun init(c: KeyedDecodingContainer) = Result(
                id = c.decodeIfPresent<String>("id") ?: "",
                ok = c.decodeIfPresent<Boolean>("ok") ?: false,
                error = c.decodeIfPresent<String>("error"),
            )
        }
    }

    val okCount: Int
        get() = results.count { it.ok }
    val failedCount: Int
        get() = results.count { !it.ok }

    internal object Serializer : HandWrittenCodable<DocumentBulkResponse>("DocumentBulkResponse") {
        override fun init(c: KeyedDecodingContainer) = DocumentBulkResponse(results = c.decodeIfPresent<List<Result>>("results").orEmpty())
    }
}

/** `POST …/extract` with text that was read on the device. Without a body the server reads the file. */
@Serializable
data class DocumentTextExtractRequest(val mode: String, val text: String, val kind: DocumentKind?) {
    constructor(text: String, kind: DocumentKind? = null) : this(mode = "text", text = text, kind = kind)
}

/** A file ready to be stored. The bytes stay here, so a failed upload can be tried again without another pick. */
data class DocumentUploadDraft(
    val data: ByteString,
    val filename: String,
    val mimeType: String,
    val title: String? = null,
    val kind: DocumentKind? = null,
    /** `YYYY-MM-DD`. Null: the server takes the day of the upload. */
    val documentDate: String? = null,
    val episodeIds: List<String> = emptyList(),
    /** Nothing hands the file to a model by itself. The person still can. */
    val defersAIRead: Boolean = false,
)

/** The same file is in the vault already, as [existingId]. */
data class DocumentUploadDuplicate(val existingId: String) : Exception() {
    companion object {
        const val reason = "duplicateExists"

        /** Null for every other refusal. */
        fun existingId(`in`: APIRefusalDetail): String? =
            `in`.meta.existingId?.takeIf { `in`.meta.reason == reason && it.isNotEmpty() }
    }
}

/** [isDuplicate]: the same bytes were there before. The server answers with that document, and it counts as stored. */
data class DocumentUploadOutcome(val document: InboundDocument, val isDuplicate: Boolean)

/** [isNew] is false when the document was there before. Whoever throws its upload away later must leave that one alone. */
data class DocumentStoredFile(val id: String, val isNew: Boolean)

/** Why an operation on a document did not go through, so no page has to look at an error of the wire. */
sealed class DocumentOperationError : Exception() {
    data class Upload(val error: DocumentUploadError) : DocumentOperationError()

    /** The area is switched off. */
    data object ModuleDisabled : DocumentOperationError() { private fun readResolve(): Any = ModuleDisabled }

    /** Nobody is signed in. */
    data object NotAuthenticated : DocumentOperationError() { private fun readResolve(): Any = NotAuthenticated }

    /** It ran, but nobody asks for it any more. Nothing is shown and nothing is said. */
    data object Superseded : DocumentOperationError() { private fun readResolve(): Any = Superseded }
}

/** What a write did. The middle case is the point: some went through and some did not. */
sealed interface DocumentWriteOutcome {
    data class Completed(val succeeded: Int) : DocumentWriteOutcome
    data class Partial(val succeeded: List<String>, val failed: List<String>) : DocumentWriteOutcome
    data class Failed(val error: DocumentOperationError) : DocumentWriteOutcome

    /** Null when at least a part went through. */
    val failure: DocumentOperationError?
        get() = (this as? Failed)?.error

    val succeededCount: Int
        get() = when (this) {
            is Completed -> succeeded
            is Partial -> succeeded.size
            is Failed -> 0
        }

    val failedCount: Int
        get() = when (this) {
            is Completed -> 0
            is Partial -> failed.size
            is Failed -> 1
        }

    /** Something was done and nothing refused. */
    val isComplete: Boolean
        get() = this is Completed && succeeded > 0
}

/** What became of everything one pick brought. A file that could not be read never reached the server, so it is counted apart. */
data class DocumentImportOutcome(val selected: Int, val uploaded: Int, val unreadable: Int, val failures: List<DocumentOperationError>) {
    val failedCount: Int
        get() = unreadable + failures.size

    /** Nothing picked is nothing done. */
    val isComplete: Boolean
        get() = failedCount == 0 && selected > 0 && uploaded == selected
}

/** Known before the upload from [DocumentUsage], or said by the server. */
sealed class DocumentUploadError : Exception() {
    data class FileTooLarge(val maxFileBytes: Long) : DocumentUploadError()
    data class QuotaExceeded(val quotaBytes: Long, val usedBytes: Long) : DocumentUploadError()
    data object UnsupportedType : DocumentUploadError() { private fun readResolve(): Any = UnsupportedType }
    data object RateLimited : DocumentUploadError() { private fun readResolve(): Any = RateLimited }

    /** [status] is what the server answered with. Null: it never answered. A file that was kept is sent again or not by it. */
    data class Generic(val detail: String, val status: Int? = null) : DocumentUploadError()
}

/** How a picked file is filed: by the server, or as part of an imaging exam on its day. */
data class DocumentUploadPreset(val kind: DocumentKind?, val documentDate: String?, val defersAIRead: Boolean) {
    fun draft(data: ByteString, filename: String, mimeType: String, episodeIds: List<String> = emptyList()): DocumentUploadDraft =
        DocumentUploadDraft(
            data = data, filename = filename, mimeType = mimeType, kind = kind, documentDate = documentDate, episodeIds = episodeIds,
            defersAIRead = defersAIRead,
        )

    companion object {
        val vault = DocumentUploadPreset(kind = null, documentDate = null, defersAIRead = false)

        /** No model reads pictures of an exam by itself. */
        fun imaging(day: String?): DocumentUploadPreset = DocumentUploadPreset(kind = DocumentKind.imaging, documentDate = day, defersAIRead = true)

        /** A page of the vaccination card, on the day of the dose. */
        fun vaccination(day: String?): DocumentUploadPreset =
            DocumentUploadPreset(kind = DocumentKind.vaccination, documentDate = day, defersAIRead = false)
    }
}
