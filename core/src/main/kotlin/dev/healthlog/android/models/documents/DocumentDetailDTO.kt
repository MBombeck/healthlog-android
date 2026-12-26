package dev.healthlog.android.models.documents

import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** One document with what was read from it. On the wire both lie in one object. */
@Serializable(with = InboundDocumentDetail.Serializer::class)
data class InboundDocumentDetail(
    val document: InboundDocument,
    val facts: List<ExtractedFact>,
    /** A part of the document was cut or not read. */
    val extractionIncomplete: Boolean = false,
    /** Null from an older server. */
    val related: RelatedLinks? = null,
    /** The imaging exams it is filed with, the oldest first. Null from an older server, or without the right to see them. */
    val imagingLinks: List<DocumentImagingLink>? = null,
) {
    val id: String
        get() = document.id
    val summary: String?
        get() = document.resolvedSummary
    val summaryGeneratedAt: String?
        get() = document.summaryGeneratedAt
    val labFactCount: Int
        get() = labFactCount(`in` = facts)

    internal object Serializer : HandWrittenCodable<InboundDocumentDetail>("InboundDocumentDetail") {
        override fun init(c: KeyedDecodingContainer) = InboundDocumentDetail(
            document = c.json.decodeFromJsonElement(InboundDocument.serializer(), c.values),
            facts = c.decodeIfPresent<List<ExtractedFact>>("facts").orEmpty(),
            extractionIncomplete = tryOrNull { c.decodeIfPresent<Boolean>("extractionIncomplete") } ?: false,
            related = tryOrNull { c.decodeIfPresent<RelatedLinks>("related") },
            imagingLinks = DocumentImagingLink.decodeList(c, forKey = "imagingLinks"),
        )
    }

    companion object {
        /** Lab values that were read and not rejected, confirmed or not. */
        fun labFactCount(`in`: List<ExtractedFact>): Int =
            `in`.count { it.factType == ExtractedFactType.observation && it.status != ExtractedFactStatus.rejected }

        /** The ones that stand in Labs because the person confirmed them. One that still waits for its review is not there yet. */
        fun confirmedLabFactCount(`in`: List<ExtractedFact>): Int =
            `in`.count { it.factType == ExtractedFactType.observation && it.status == ExtractedFactStatus.approved }

        /** What the person can decide about: still open, and of a kind this version can show. */
        fun pendingFacts(`in`: List<ExtractedFact>): List<ExtractedFact> =
            `in`.filter { it.status == ExtractedFactStatus.pending && it.factType != ExtractedFactType.unknown }
    }
}
