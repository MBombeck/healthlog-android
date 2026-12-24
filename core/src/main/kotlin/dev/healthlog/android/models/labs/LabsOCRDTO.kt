package dev.healthlog.android.models.labs

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// A lab report read by the server: whether it can, the run that reads it, and
// the rows a person confirmed. Nothing the review does not need can fail the read.

/** `GET /api/labs/ocr/capability` */
@Serializable(with = LabsOCRCapability.Serializer::class)
data class LabsOCRCapability(val available: Boolean, val mode: Mode?, val pdfSupported: Boolean) {
    enum class Mode(override val rawValue: String) : RawRepresentable {
        /** The picture itself, or the PDF. */
        vision("vision"),

        /** Only text that was recognised on the device. */
        text("text"),
    }

    /** Only with a mode this app knows. */
    val offersServerRead: Boolean
        get() = available && mode != null

    internal object Serializer : HandWrittenCodable<LabsOCRCapability>("LabsOCRCapability") {
        override fun init(c: KeyedDecodingContainer) = LabsOCRCapability(
            available = tryOrNull { c.decodeIfPresent<Boolean>("available") } ?: false,
            mode = tryOrNull { c.decodeIfPresent<String>("mode") }?.let { Mode.entries.fromRawValue(it) },
            pdfSupported = tryOrNull { c.decodeIfPresent<Boolean>("pdfSupported") } ?: false,
        )
    }
}

/** How sure the reader is of each part, 0 to 1. */
@Serializable(with = LabsOCRConfidence.Serializer::class)
data class LabsOCRConfidence(val analyte: Double, val value: Double, val unit: Double, val range: Double) {
    val isWeak: Boolean
        get() = minOf(analyte, value, unit, range) < reviewThreshold

    internal object Serializer : HandWrittenCodable<LabsOCRConfidence>("LabsOCRConfidence") {
        override fun init(c: KeyedDecodingContainer) = LabsOCRConfidence(
            analyte = tryOrNull { c.decodeIfPresent<Double>("analyte") } ?: 1.0,
            value = tryOrNull { c.decodeIfPresent<Double>("value") } ?: 1.0,
            unit = tryOrNull { c.decodeIfPresent<Double>("unit") } ?: 1.0,
            range = tryOrNull { c.decodeIfPresent<Double>("range") } ?: 1.0,
        )
    }

    companion object {
        /** Below it a part is worth a second look. */
        const val reviewThreshold = 0.6
    }
}

/** A reading the server proposes. */
@Serializable(with = LabsOCRRow.Serializer::class)
data class LabsOCRRow(
    val analyte: String,
    val value: Double? = null,
    val valueText: String? = null,
    val unit: String? = null,
    val referenceLow: Double? = null,
    val referenceHigh: Double? = null,
    /** The range as printed: "3,5 - 5,0", "negative". */
    val referenceText: String? = null,
    val takenAt: String? = null,
    val confidence: LabsOCRConfidence? = null,
    /** The marker the server found for it. */
    val biomarkerId: String? = null,
    val markerUnit: String? = null,
    /** Further units that marker takes. Null from an older server. */
    val markerUnits: List<BiomarkerUnitFactor>? = null,
    /** The reading that is there already and that this one repeats. */
    val duplicateOf: String? = null,
) {
    internal object Serializer : HandWrittenCodable<LabsOCRRow>("LabsOCRRow") {
        override fun init(c: KeyedDecodingContainer) = LabsOCRRow(
            analyte = tryOrNull { c.decodeIfPresent<String>("analyte") } ?: "",
            value = tryOrNull { c.decodeIfPresent<Double>("value") },
            valueText = text(c, "valueText"),
            unit = text(c, "unit"),
            referenceLow = tryOrNull { c.decodeIfPresent<Double>("referenceLow") },
            referenceHigh = tryOrNull { c.decodeIfPresent<Double>("referenceHigh") },
            referenceText = text(c, "referenceText"),
            takenAt = text(c, "takenAt"),
            confidence = tryOrNull { c.decodeIfPresent<LabsOCRConfidence>("confidence") },
            biomarkerId = text(c, "biomarkerId"),
            markerUnit = text(c, "markerUnit"),
            markerUnits = tryOrNull { c.decodeIfPresent<List<BiomarkerUnitFactor>>("markerUnits") },
            duplicateOf = text(c, "duplicateOf"),
        )

        private fun text(c: KeyedDecodingContainer, key: String): String? =
            tryOrNull { c.decodeIfPresent<String>(key) }?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
    }
}

/** Why a scan stopped before its last read. */
enum class LabsOCRStop(override val rawValue: String) : RawRepresentable {
    /** Nothing is left of the day's budget. */
    budget("budget"),

    /** Reading was switched off meanwhile. */
    unavailable("unavailable"),
    error("error"),
}

/** What a run read, with every limit it met. */
@Serializable(with = LabsOCRExtractResult.Serializer::class)
data class LabsOCRExtractResult(
    val reportDate: String? = null,
    val rows: List<LabsOCRRow>,
    /** Pages whose read ended at the reader's limit, empty when the report went as one. Null: nothing was cut. */
    val truncatedPages: List<Int>? = null,
    val unreadPages: List<Int> = emptyList(),
    val stoppedBy: LabsOCRStop? = null,
    val pageCoverage: PageCoverage? = null,
    val rowsCapped: RowsCapped? = null,
) {
    @Serializable
    data class PageCoverage(val read: Int, val total: Int)

    @Serializable
    data class RowsCapped(val kept: Int, val found: Int)

    internal object Serializer : HandWrittenCodable<LabsOCRExtractResult>("LabsOCRExtractResult") {
        override fun init(c: KeyedDecodingContainer) = LabsOCRExtractResult(
            reportDate = tryOrNull { c.decodeIfPresent<String>("reportDate") },
            rows = tryOrNull { c.decodeLossyArray<LabsOCRRow>("rows") }.orEmpty().filter { it.analyte.isNotEmpty() },
            truncatedPages = tryOrNull { c.nestedContainer("truncated") }
                ?.let { cut -> tryOrNull { cut.decodeIfPresent<List<Int>>("pages") }.orEmpty() },
            unreadPages = tryOrNull { c.decodeIfPresent<List<Int>>("unreadPages") }.orEmpty(),
            stoppedBy = tryOrNull { c.decodeIfPresent<String>("stoppedBy") }?.let { LabsOCRStop.entries.fromRawValue(it) },
            pageCoverage = tryOrNull { c.decodeIfPresent<PageCoverage>("pageCoverage") },
            rowsCapped = tryOrNull { c.decodeIfPresent<RowsCapped>("rowsCapped") },
        )
    }
}

/** `POST /api/labs/ocr/commit`: only what a person confirmed. */
@Serializable
data class LabsOCRCommitRequest(val rows: List<Row>) {
    @Serializable
    data class Row(
        val analyte: String,
        val value: Double?,
        val valueText: String?,
        val unit: String?,
        val referenceLow: Double?,
        val referenceHigh: Double?,
        val referenceText: String?,
        val takenAt: String,
        val biomarkerId: String?,
        /** False keeps the printed name from becoming another spelling of the chosen marker; left out, the server remembers it. */
        val rememberAlias: Boolean? = null,
    )

    companion object {
        /** The server takes no more at once. */
        const val maxRows = 400
    }
}

@Serializable(with = LabsOCRCommitResult.Serializer::class)
data class LabsOCRCommitResult(val insertedCount: Int, val skipped: List<Skipped>) {
    /** [reason]: `duplicate`, `unit_mismatch`, `unknown_biomarker`, or a newer one. */
    @Serializable
    data class Skipped(val analyte: String, val reason: String)

    internal object Serializer : HandWrittenCodable<LabsOCRCommitResult>("LabsOCRCommitResult") {
        override fun init(c: KeyedDecodingContainer) = LabsOCRCommitResult(
            insertedCount = tryOrNull { c.decodeIfPresent<List<JsonElement>>("inserted") }.orEmpty().size,
            skipped = tryOrNull { c.decodeLossyArray<Skipped>("skipped") }.orEmpty(),
        )
    }
}

// omitted: Tolerant: `decodeLossyArray` skips what it cannot read
// omitted: IgnoredObject, inserted, truncated, pages: only counted, or read where they stand
