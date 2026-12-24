package dev.healthlog.android.models.documents

import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import kotlinx.serialization.Serializable

// The answers of `/api/documents/inbound`. A file that was uploaded is only
// stored; reading it with a model is an action of its own. How a file is shown
// is decided by what the server says about it, never guessed from its type.

/** A kind this app does not know counts as [other]. */
@Serializable(with = DocumentKind.Serializer::class)
enum class DocumentKind(override val rawValue: String) : RawRepresentable {
    doctorReport("DOCTOR_REPORT"),
    dischargeLetter("DISCHARGE_LETTER"),
    labResult("LAB_RESULT"),
    imaging("IMAGING"),
    prescription("PRESCRIPTION"),
    sickNote("SICK_NOTE"),
    referral("REFERRAL"),
    insurance("INSURANCE"),
    vaccination("VACCINATION"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    object Serializer : TolerantServerEnum<DocumentKind>(DocumentKind.entries, unknownFallback = other)
}

@Serializable(with = DocumentStatus.Serializer::class)
enum class DocumentStatus(override val rawValue: String) : RawRepresentable {
    /** Uploaded, never read. */
    stored("STORED"),
    extracting("EXTRACTING"),
    extracted("EXTRACTED"),
    failed("FAILED"),
    confirmed("CONFIRMED"),
    discarded("DISCARDED"),
    ;

    object Serializer : TolerantServerEnum<DocumentStatus>(DocumentStatus.entries, unknownFallback = stored)
}

/** Shown in the app or only handed over. The second is the safe one for a word nobody knows. */
@Serializable(with = DocumentServingClass.Serializer::class)
enum class DocumentServingClass(override val rawValue: String) : RawRepresentable {
    `inline`("inline"),
    attachment("attachment"),
    ;

    object Serializer : TolerantServerEnum<DocumentServingClass>(DocumentServingClass.entries, unknownFallback = attachment)
}

/** How the text for the search was read from the file. */
@Serializable(with = DocumentContentIndexSource.Serializer::class)
enum class DocumentContentIndexSource(override val rawValue: String) : RawRepresentable {
    vision("vision"),
    textOCR("text-ocr"),
    localPDF("local-pdf"),
    localOCR("local-ocr"),
    unknown("unknown"),
    ;

    /** A model saw the original. A word this app does not know is not taken for one. */
    val isAiReadSource: Boolean
        get() = this == vision

    object Serializer : TolerantServerEnum<DocumentContentIndexSource>(DocumentContentIndexSource.entries, unknownFallback = unknown)
}

/** An episode of illness the document is filed under. */
@Serializable(with = DocumentConditionLink.Serializer::class)
data class DocumentConditionLink(val episodeId: String, val name: String) {
    val id: String
        get() = episodeId

    internal object Serializer : HandWrittenCodable<DocumentConditionLink>("DocumentConditionLink") {
        override fun init(c: KeyedDecodingContainer) = DocumentConditionLink(
            episodeId = c.decodeIfPresent<String>("episodeId") ?: "",
            name = c.decodeIfPresent<String>("name") ?: "",
        )

        override fun encode(value: DocumentConditionLink, c: KeyedEncodingContainer) {
            c.encode(value.episodeId, "episodeId")
            c.encode(value.name, "name")
        }
    }
}

/** What is known about a stored file. The file itself is fetched by itself. */
@Serializable(with = InboundDocument.Serializer::class)
data class InboundDocument(
    val id: String,
    val kind: DocumentKind,
    val title: String?,
    val filename: String?,
    val mimeType: String,
    val byteSize: Long,
    val status: DocumentStatus,
    val providerType: String?,
    /** As the model read it from the page. */
    val reportDate: String?,
    /** The day the person filed it under, `YYYY-MM-DD`. */
    val documentDate: String?,
    val errorReason: String?,
    val factCount: Int,
    val pendingCount: Int,
    val conditionLinks: List<DocumentConditionLink>,
    val servingClass: DocumentServingClass,
    /** Its text can be searched. */
    val hasContentIndex: Boolean = false,
    val contentIndexSource: DocumentContentIndexSource? = null,
    /** What the document is, in plain words. Only with a single document, never in a list. */
    val summary: String? = null,
    val summaryGeneratedAt: String? = null,
    /** How the last reading by the server ended. Null when it went well or never ran. */
    val lastIndexOutcome: String? = null,
    /** Where an imported document came from, as the server names it. */
    val sourceSystem: String? = null,
    /** Read through [sourceLink] only. */
    val sourceUrl: String? = null,
    val createdAt: String,
    val updatedAt: String,
) {
    /** Then nobody tries again. */
    val isTooLargeToRead: Boolean
        get() = lastIndexOutcome == "resource-limit"

    /** The server could not read the scan. The file is fine, and a model may still read it. */
    val ocrFailed: Boolean
        get() = lastIndexOutcome == "ocr-failed"

    val sourceLink: DocumentSourceLink?
        get() = DocumentSourceLink.of(system = sourceSystem, url = sourceUrl)

    /** A doctor report the server wrote by its schedule. */
    val isScheduledReport: Boolean
        get() = sourceSystem?.uppercase(Locale.ROOT) == "REPORT_SCHEDULE"

    val isAiRead: Boolean
        get() = hasContentIndex && contentIndexSource?.isAiReadSource == true

    val resolvedSummary: String?
        get() = summary?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    val displayDate: String
        get() = if (documentDate.isNullOrEmpty()) createdAt else documentDate

    /** Null when neither has a name; the card then says "Untitled". */
    val resolvedTitle: String?
        get() = title?.ifEmpty { null } ?: filename?.ifEmpty { null }

    internal object Serializer : HandWrittenCodable<InboundDocument>("InboundDocument") {
        override fun init(c: KeyedDecodingContainer) = InboundDocument(
            id = c.decodeIfPresent<String>("id") ?: "",
            kind = c.decodeIfPresent<DocumentKind>("kind") ?: DocumentKind.other,
            title = c.decodeIfPresent<String>("title"),
            filename = c.decodeIfPresent<String>("filename"),
            mimeType = c.decodeIfPresent<String>("mimeType") ?: "application/octet-stream",
            byteSize = c.decodeFlexibleInt("byteSize") ?: 0,
            status = c.decodeIfPresent<DocumentStatus>("status") ?: DocumentStatus.stored,
            providerType = c.decodeIfPresent<String>("providerType"),
            reportDate = c.decodeIfPresent<String>("reportDate"),
            documentDate = c.decodeIfPresent<String>("documentDate"),
            errorReason = c.decodeIfPresent<String>("errorReason"),
            factCount = c.decodeFlexibleInt("factCount")?.toInt() ?: 0,
            pendingCount = c.decodeFlexibleInt("pendingCount")?.toInt() ?: 0,
            conditionLinks = c.decodeIfPresent<List<DocumentConditionLink>>("conditionLinks").orEmpty(),
            servingClass = c.decodeIfPresent<DocumentServingClass>("servingClass") ?: DocumentServingClass.attachment,
            hasContentIndex = c.decodeIfPresent<Boolean>("hasContentIndex") ?: false,
            contentIndexSource = decodeTolerantSource(c),
            summary = c.decodeIfPresent<String>("summary"),
            summaryGeneratedAt = c.decodeIfPresent<String>("summaryGeneratedAt"),
            lastIndexOutcome = tryOrNull { c.decodeIfPresent<String>("lastIndexOutcome") },
            sourceSystem = tryOrNull { c.decodeIfPresent<String>("sourceSystem") },
            sourceUrl = tryOrNull { c.decodeIfPresent<String>("sourceUrl") },
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
        )

        private fun decodeTolerantSource(c: KeyedDecodingContainer): DocumentContentIndexSource? {
            val raw = tryOrNull { c.decodeIfPresent<String>("contentIndexSource") }?.ifEmpty { null } ?: return null
            return DocumentContentIndexSource.entries.fromRawValue(raw) ?: DocumentContentIndexSource.unknown
        }
    }
}

/** A whole number, one with a fraction, or one in quotes. Anything else is none, and costs nothing beside it. */
internal fun KeyedDecodingContainer.decodeFlexibleInt(forKey: String): Long? =
    flexInt(forKey) ?: tryOrNull { decodeIfPresent<String>(forKey) }?.toLongOrNull()

internal fun KeyedDecodingContainer.flexInt(forKey: String): Long? =
    tryOrNull { decodeIfPresent<Long>(forKey) } ?: tryOrNull { decodeIfPresent<Double>(forKey) }?.toLong()

/** A page of the vault. [nextCursor] fetches the next one, null after the last. */
@Serializable(with = InboundDocumentList.Serializer::class)
data class InboundDocumentList(val documents: List<InboundDocument>, val nextCursor: String?) {
    internal object Serializer : HandWrittenCodable<InboundDocumentList>("InboundDocumentList") {
        override fun init(c: KeyedDecodingContainer) = InboundDocumentList(
            documents = c.decodeIfPresent<List<InboundDocument>>("documents").orEmpty(),
            nextCursor = c.decodeIfPresent<String>("nextCursor"),
        )
    }
}

/** How much of the vault can be searched by its text. */
@Serializable(with = DocumentContentIndex.Serializer::class)
data class DocumentContentIndex(val enabled: Boolean, val indexedCount: Int, val totalCount: Int) {
    val hasUnindexed: Boolean
        get() = totalCount > indexedCount

    internal object Serializer : HandWrittenCodable<DocumentContentIndex>("DocumentContentIndex") {
        override fun init(c: KeyedDecodingContainer) = DocumentContentIndex(
            enabled = c.decodeIfPresent<Boolean>("enabled") ?: false,
            indexedCount = c.flexInt("indexedCount")?.toInt() ?: 0,
            totalCount = c.flexInt("totalCount")?.toInt() ?: 0,
        )
    }
}

/** How full the vault is and what fits in. Read before an upload is offered. */
@Serializable(with = DocumentUsage.Serializer::class)
data class DocumentUsage(
    val usedBytes: Long,
    val quotaBytes: Long,
    val maxFileBytes: Long,
    val acceptedExtensions: List<String>,
    val linkedEpisodes: List<DocumentConditionLink>,
    /** The server could read documents with a model. Whether the person agreed is another question. */
    val assistAvailable: Boolean = false,
    val contentIndex: DocumentContentIndex? = null,
    /** Null from an older server, 0 in the record of someone else. */
    val deletedCount: Int? = null,
) {
    val remainingBytes: Long
        get() = maxOf(0, quotaBytes - usedBytes)

    /** 0 to 1. */
    val usedFraction: Double
        get() = if (quotaBytes > 0) (usedBytes.toDouble() / quotaBytes).coerceIn(0.0, 1.0) else 0.0

    internal object Serializer : HandWrittenCodable<DocumentUsage>("DocumentUsage") {
        override fun init(c: KeyedDecodingContainer) = DocumentUsage(
            usedBytes = c.flexInt("usedBytes") ?: 0,
            quotaBytes = c.flexInt("quotaBytes") ?: 0,
            maxFileBytes = c.flexInt("maxFileBytes") ?: 0,
            acceptedExtensions = c.decodeIfPresent<List<String>>("acceptedExtensions").orEmpty(),
            linkedEpisodes = c.decodeIfPresent<List<DocumentConditionLink>>("linkedEpisodes").orEmpty(),
            assistAvailable = c.decodeIfPresent<Boolean>("assistAvailable") ?: false,
            contentIndex = c.decodeIfPresent<DocumentContentIndex>("contentIndex"),
            deletedCount = tryOrNull { c.decodeIfPresent<Int>("deletedCount") },
        )
    }
}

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
        /** Lab values that were read and not rejected. */
        fun labFactCount(`in`: List<ExtractedFact>): Int =
            `in`.count { it.factType == ExtractedFactType.observation && it.status != ExtractedFactStatus.rejected }
    }
}
