package dev.healthlog.android.models.documents

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** How a model would file the document. Nothing of it is written; the person takes it over field by field. */
@Serializable(with = DocumentSuggestion.Serializer::class)
data class DocumentSuggestion(
    val title: String?,
    /** Null also for a kind this app does not know: then none is offered. */
    val kind: DocumentKind?,
    val documentDate: String?,
) {
    val hasAny: Boolean
        get() = !title.isNullOrEmpty() || kind != null || !documentDate.isNullOrEmpty()

    internal object Serializer : HandWrittenCodable<DocumentSuggestion>("DocumentSuggestion") {
        override fun init(c: KeyedDecodingContainer) = DocumentSuggestion(
            title = c.decodeIfPresent<String>("title"),
            kind = c.decodeIfPresent<String>("kind")?.let { DocumentKind.entries.fromRawValue(it) },
            documentDate = c.decodeIfPresent<String>("documentDate"),
        )
    }
}

@Serializable(with = DocumentSuggestResponse.Serializer::class)
data class DocumentSuggestResponse(val suggestions: DocumentSuggestion) {
    internal object Serializer : HandWrittenCodable<DocumentSuggestResponse>("DocumentSuggestResponse") {
        override fun init(c: KeyedDecodingContainer) = DocumentSuggestResponse(
            suggestions = c.decodeIfPresent<DocumentSuggestion>("suggestions")
                ?: DocumentSuggestion(title = null, kind = null, documentDate = null),
        )
    }
}

/** What the document is about, or its text. Kept nowhere, and no diagnosis. */
@Serializable
data class DocumentSummary(val summary: String? = null, val text: String? = null) {
    val prose: String?
        get() = summary?.ifEmpty { null } ?: text?.ifEmpty { null }
}

enum class DocumentSummaryMode(override val rawValue: String) : RawRepresentable {
    summary("summary"),
    text("text"),
}

@Serializable(with = DocumentIndexResult.Serializer::class)
data class DocumentIndexResult(val documentId: String, val indexed: Boolean, val tokenCount: Int) {
    internal object Serializer : HandWrittenCodable<DocumentIndexResult>("DocumentIndexResult") {
        override fun init(c: KeyedDecodingContainer) = DocumentIndexResult(
            documentId = c.decodeIfPresent<String>("documentId") ?: "",
            indexed = c.decodeIfPresent<Boolean>("indexed") ?: false,
            tokenCount = c.flexInt("tokenCount")?.toInt() ?: 0,
        )
    }
}

/** The server reads the rest of the vault by itself. Said as yes or no, or as a number. */
@Serializable(with = DocumentReindexResult.Serializer::class)
data class DocumentReindexResult(val enqueued: Boolean) {
    internal object Serializer : HandWrittenCodable<DocumentReindexResult>("DocumentReindexResult") {
        override fun init(c: KeyedDecodingContainer) = DocumentReindexResult(
            enqueued = tryOrNull { c.decodeIfPresent<Boolean>("enqueued") }
                ?: tryOrNull { c.decodeIfPresent<Double>("enqueued") }?.let { it > 0 } ?: false,
        )
    }
}

/** The same body as [DocumentTextExtractRequest], for the other routes that take text. */
@Serializable
data class DocumentAiTextRequest(val mode: String, val text: String, val kind: DocumentKind?) {
    constructor(text: String, kind: DocumentKind? = null) : this(mode = "text", text = text, kind = kind)
}
