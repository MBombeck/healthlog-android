package dev.healthlog.android.models.labs

import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// The answers of the labs routes. The server resolves the name, the unit and
// the range of a linked reading and judges it; the app shows both and works
// out neither.

/** The server's verdict against the reference range. Informative, never an alarm. A value on the limit is in range. */
@Serializable(with = LabRangeStatus.Serializer::class)
enum class LabRangeStatus(override val rawValue: String) : RawRepresentable {
    inRange("in-range"),
    below("below"),
    above("above"),

    /** Also for a word this app does not know. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<LabRangeStatus>(LabRangeStatus.entries, unknownFallback = unknown)
}

/** A reading in the list. Its note is only said to exist; the text comes with [LabResultDetailDTO]. */
@Serializable(with = LabResultDTO.Serializer::class)
data class LabResultDTO(
    val id: String,
    /** The marker it belongs to. Null for a reading with a free name. */
    val biomarkerId: String?,
    val panel: String?,
    val analyte: String,
    /** Null for a reading in words and for one the server has no number of. Never 0 in its place. */
    val value: Double?,
    /** "negative" and the like. The server fills this or [value], not both. */
    val valueText: String? = null,
    val unit: String,
    val referenceLow: Double?,
    val referenceHigh: Double?,
    val takenAt: String,
    val source: String,
    val hasNote: Boolean,
    val rangeStatus: LabRangeStatus,
    val createdAt: String,
    val updatedAt: String,
    /** The server turned the printed value into the unit of the marker. What was printed follows. */
    val converted: Boolean? = null,
    val sourceValue: Double? = null,
    val sourceUnit: String? = null,
    val printedReferenceText: String? = null,
    /** The server cannot say which unit the number or the bound is in. Null from a server that does not know the case. */
    val unitMissing: Boolean? = null,
) {
    /** Neither a number nor a word. */
    val valueIsAbsent: Boolean
        get() = value == null && valueText.isNullOrEmpty()

    val isQualitative: Boolean
        get() = !valueText.isNullOrEmpty()

    /** Then name, unit and range are the marker's and read-only. */
    val isLinked: Boolean
        get() = biomarkerId != null

    internal object Serializer : HandWrittenCodable<LabResultDTO>("LabResultDTO") {
        override fun init(c: KeyedDecodingContainer) = LabResultDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            biomarkerId = c.decodeIfPresent<String>("biomarkerId"),
            panel = c.decodeIfPresent<String>("panel"),
            analyte = c.decodeIfPresent<String>("analyte") ?: "",
            value = c.decodeIfPresent<Double>("value"),
            valueText = c.decodeIfPresent<String>("valueText"),
            unit = c.decodeIfPresent<String>("unit") ?: "",
            referenceLow = c.decodeIfPresent<Double>("referenceLow"),
            referenceHigh = c.decodeIfPresent<Double>("referenceHigh"),
            takenAt = c.decodeIfPresent<String>("takenAt") ?: "",
            source = c.decodeIfPresent<String>("source") ?: "MANUAL",
            hasNote = c.decodeIfPresent<Boolean>("hasNote") ?: false,
            rangeStatus = c.decodeIfPresent<LabRangeStatus>("rangeStatus") ?: LabRangeStatus.unknown,
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            converted = tryOrNull { c.decodeIfPresent<Boolean>("converted") },
            sourceValue = tryOrNull { c.decodeIfPresent<Double>("sourceValue") },
            sourceUnit = tryOrNull { c.decodeIfPresent<String>("sourceUnit") },
            printedReferenceText = tryOrNull { c.decodeIfPresent<String>("printedReferenceText") },
            unitMissing = tryOrNull { c.decodeIfPresent<Boolean>("unitMissing") },
        )

        override fun encode(value: LabResultDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeIfPresent(value.biomarkerId, "biomarkerId")
            c.encodeIfPresent(value.panel, "panel")
            c.encode(value.analyte, "analyte")
            // Left out when there is none, so it stays absent on the way back.
            c.encodeIfPresent(value.value, "value")
            c.encodeIfPresent(value.valueText, "valueText")
            c.encode(value.unit, "unit")
            c.encodeIfPresent(value.referenceLow, "referenceLow")
            c.encodeIfPresent(value.referenceHigh, "referenceHigh")
            c.encode(value.takenAt, "takenAt")
            c.encode(value.source, "source")
            c.encode(value.hasNote, "hasNote")
            c.encode(value.rangeStatus, "rangeStatus")
            c.encode(value.createdAt, "createdAt")
            c.encode(value.updatedAt, "updatedAt")
            c.encodeIfPresent(value.converted, "converted")
            c.encodeIfPresent(value.sourceValue, "sourceValue")
            c.encodeIfPresent(value.sourceUnit, "sourceUnit")
            c.encodeIfPresent(value.printedReferenceText, "printedReferenceText")
            c.encodeIfPresent(value.unitMissing, "unitMissing")
        }
    }
}

/** One reading by itself, with its note. */
@Serializable(with = LabResultDetailDTO.Serializer::class)
data class LabResultDetailDTO(
    val id: String,
    val biomarkerId: String?,
    val panel: String?,
    val analyte: String,
    val value: Double?,
    val valueText: String? = null,
    val unit: String,
    val referenceLow: Double?,
    val referenceHigh: Double?,
    val takenAt: String,
    val source: String,
    val rangeStatus: LabRangeStatus,
    val createdAt: String,
    val updatedAt: String,
    val note: String?,
    val converted: Boolean? = null,
    val sourceValue: Double? = null,
    val sourceUnit: String? = null,
    val printedReferenceText: String? = null,
    val unitMissing: Boolean? = null,
    /** Null from an older server. */
    val related: RelatedLinks? = null,
) {
    val isLinked: Boolean
        get() = biomarkerId != null

    val valueIsAbsent: Boolean
        get() = value == null && valueText.isNullOrEmpty()

    val isQualitative: Boolean
        get() = !valueText.isNullOrEmpty()

    internal object Serializer : HandWrittenCodable<LabResultDetailDTO>("LabResultDetailDTO") {
        override fun init(c: KeyedDecodingContainer) = LabResultDetailDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            biomarkerId = c.decodeIfPresent<String>("biomarkerId"),
            panel = c.decodeIfPresent<String>("panel"),
            analyte = c.decodeIfPresent<String>("analyte") ?: "",
            value = c.decodeIfPresent<Double>("value"),
            valueText = c.decodeIfPresent<String>("valueText"),
            unit = c.decodeIfPresent<String>("unit") ?: "",
            referenceLow = c.decodeIfPresent<Double>("referenceLow"),
            referenceHigh = c.decodeIfPresent<Double>("referenceHigh"),
            takenAt = c.decodeIfPresent<String>("takenAt") ?: "",
            source = c.decodeIfPresent<String>("source") ?: "MANUAL",
            rangeStatus = c.decodeIfPresent<LabRangeStatus>("rangeStatus") ?: LabRangeStatus.unknown,
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            note = c.decodeIfPresent<String>("note"),
            converted = tryOrNull { c.decodeIfPresent<Boolean>("converted") },
            sourceValue = tryOrNull { c.decodeIfPresent<Double>("sourceValue") },
            sourceUnit = tryOrNull { c.decodeIfPresent<String>("sourceUnit") },
            printedReferenceText = tryOrNull { c.decodeIfPresent<String>("printedReferenceText") },
            unitMissing = tryOrNull { c.decodeIfPresent<Boolean>("unitMissing") },
            related = tryOrNull { c.decodeIfPresent<RelatedLinks>("related") },
        )
    }
}

/** A marker of the person's catalogue. The readings linked to it take its unit and range. */
@Serializable(with = BiomarkerDTO.Serializer::class)
data class BiomarkerDTO(
    val id: String,
    val name: String,
    val unit: String,
    val lowerBound: Double?,
    val upperBound: Double?,
    val panel: String?,
    val hasContext: Boolean,
    val context: String?,
    /** Not offered any more, but its readings stay and are shown. Missing means visible. */
    val hidden: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    /** Other spellings of its name. */
    val aliases: List<String> = emptyList(),
    /** Further units a reading may come in. Null from a server that has none: then the app offers neither an editor nor a choice. */
    val units: List<BiomarkerUnitFactor>? = null,
) {
    internal object Serializer : HandWrittenCodable<BiomarkerDTO>("BiomarkerDTO") {
        override fun init(c: KeyedDecodingContainer) = BiomarkerDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            name = c.decodeIfPresent<String>("name") ?: "",
            unit = c.decodeIfPresent<String>("unit") ?: "",
            lowerBound = c.decodeIfPresent<Double>("lowerBound"),
            upperBound = c.decodeIfPresent<Double>("upperBound"),
            panel = c.decodeIfPresent<String>("panel"),
            hasContext = c.decodeIfPresent<Boolean>("hasContext") ?: false,
            context = c.decodeIfPresent<String>("context"),
            hidden = c.decodeIfPresent<Boolean>("hidden") ?: false,
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            aliases = tryOrNull { c.decodeIfPresent<List<String>>("aliases") }.orEmpty(),
            // A list nobody can read counts as an empty one and does not cost the marker.
            units = if (c.contains("units")) tryOrNull { c.decode<List<BiomarkerUnitFactor>>("units") }.orEmpty() else null,
        )

        override fun encode(value: BiomarkerDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.name, "name")
            c.encode(value.unit, "unit")
            c.encodeIfPresent(value.lowerBound, "lowerBound")
            c.encodeIfPresent(value.upperBound, "upperBound")
            c.encodeIfPresent(value.panel, "panel")
            c.encode(value.hasContext, "hasContext")
            c.encodeIfPresent(value.context, "context")
            c.encode(value.hidden, "hidden")
            c.encode(value.createdAt, "createdAt")
            c.encode(value.updatedAt, "updatedAt")
            c.encode(value.aliases, "aliases")
            c.encodeIfPresent(value.units, "units")
        }
    }
}

/** What a picker may offer. */
val Collection<BiomarkerDTO>.selectable: List<BiomarkerDTO>
    get() = filter { !it.hidden }

@Serializable(with = LabResultsListMeta.Serializer::class)
data class LabResultsListMeta(val total: Int, val limit: Int, val offset: Int) {
    internal object Serializer : HandWrittenCodable<LabResultsListMeta>("LabResultsListMeta") {
        override fun init(c: KeyedDecodingContainer) = LabResultsListMeta(
            total = c.decodeIfPresent<Int>("total") ?: 0,
            limit = c.decodeIfPresent<Int>("limit") ?: 0,
            offset = c.decodeIfPresent<Int>("offset") ?: 0,
        )

        override fun encode(value: LabResultsListMeta, c: KeyedEncodingContainer) {
            c.encode(value.total, "total")
            c.encode(value.limit, "limit")
            c.encode(value.offset, "offset")
        }
    }
}

/** `GET /api/labs` */
@Serializable(with = ListLabResultsResponse.Serializer::class)
data class ListLabResultsResponse(val results: List<LabResultDTO>, val meta: LabResultsListMeta? = null) {
    internal object Serializer : HandWrittenCodable<ListLabResultsResponse>("ListLabResultsResponse") {
        override fun init(c: KeyedDecodingContainer) = ListLabResultsResponse(
            results = c.decodeIfPresent<List<LabResultDTO>>("results").orEmpty(),
            meta = c.decodeIfPresent<LabResultsListMeta>("meta"),
        )

        override fun encode(value: ListLabResultsResponse, c: KeyedEncodingContainer) {
            c.encode(value.results, "results")
            c.encodeIfPresent(value.meta, "meta")
        }
    }
}

/** `GET /api/biomarkers` */
@Serializable(with = ListBiomarkersResponse.Serializer::class)
data class ListBiomarkersResponse(
    val biomarkers: List<BiomarkerDTO>,
    /** The names the person gave to panels, offered under the field for one. Empty from an older server. */
    val customPanels: List<String> = emptyList(),
) {
    internal object Serializer : HandWrittenCodable<ListBiomarkersResponse>("ListBiomarkersResponse") {
        override fun init(c: KeyedDecodingContainer) = ListBiomarkersResponse(
            biomarkers = c.decodeIfPresent<List<BiomarkerDTO>>("biomarkers").orEmpty(),
            customPanels = tryOrNull { c.decodeIfPresent<List<String>>("customPanels") }.orEmpty()
                .map { it.trimmingWhitespacesAndNewlines() }.filter { it.isNotEmpty() },
        )

        override fun encode(value: ListBiomarkersResponse, c: KeyedEncodingContainer) {
            c.encode(value.biomarkers, "biomarkers")
            c.encode(value.customPanels, "customPanels")
        }
    }
}

/**
 * `GET /api/labs/overview`: one entry per marker over the whole history, so one
 * measured years ago is there as well. The list is made of this and not of a
 * page of readings.
 *
 * The categories come resolved: their names in the reader's language, their
 * members and a verdict, in the order the person chose. While [grouped] is
 * false the list is flat. An entry this app cannot read is skipped.
 */
@Serializable(with = LabOverviewResponse.Serializer::class)
data class LabOverviewResponse(
    val markers: List<LabOverviewMarker>,
    val categories: List<LabOverviewCategory> = emptyList(),
    val grouped: Boolean = false,
) {
    internal object Serializer : HandWrittenCodable<LabOverviewResponse>("LabOverviewResponse") {
        override fun init(c: KeyedDecodingContainer): LabOverviewResponse {
            // Without this key it is no overview, and the store keeps what it falls back on instead of an empty list.
            c.decode<List<JsonElement>>("markers")
            return LabOverviewResponse(
                markers = c.decodeLossyArray<LabOverviewMarker>("markers"),
                categories = tryOrNull { c.decodeLossyArray<LabOverviewCategory>("categories") }.orEmpty(),
                grouped = tryOrNull { c.decodeIfPresent<Boolean>("grouped") } ?: false,
            )
        }

        override fun encode(value: LabOverviewResponse, c: KeyedEncodingContainer) {
            c.encode(value.markers, "markers")
            c.encode(value.categories, "categories")
            c.encode(value.grouped, "grouped")
        }
    }
}

/** How the newest readings of a category stand. [unknown] also counts those in words and those without a range. */
@Serializable(with = LabOverviewCategoryCounts.Serializer::class)
data class LabOverviewCategoryCounts(val inRange: Int = 0, val below: Int = 0, val above: Int = 0, val unknown: Int = 0) {
    internal object Serializer : HandWrittenCodable<LabOverviewCategoryCounts>("LabOverviewCategoryCounts") {
        override fun init(c: KeyedDecodingContainer) = LabOverviewCategoryCounts(
            inRange = tryOrNull { c.decodeIfPresent<Int>("inRange") } ?: 0,
            below = tryOrNull { c.decodeIfPresent<Int>("below") } ?: 0,
            above = tryOrNull { c.decodeIfPresent<Int>("above") } ?: 0,
            unknown = tryOrNull { c.decodeIfPresent<Int>("unknown") } ?: 0,
        )

        override fun encode(value: LabOverviewCategoryCounts, c: KeyedEncodingContainer) {
            c.encode(value.inRange, "inRange")
            c.encode(value.below, "below")
            c.encode(value.above, "above")
            c.encode(value.unknown, "unknown")
        }
    }
}

/** [key] says nothing by itself but stays the same; [markerKeys] are the keys of [LabOverviewMarker]. */
@Serializable(with = LabOverviewCategory.Serializer::class)
data class LabOverviewCategory(
    val key: String,
    val label: String,
    val markerKeys: List<String>,
    val counts: LabOverviewCategoryCounts = LabOverviewCategoryCounts(),
    val status: LabRangeStatus = LabRangeStatus.unknown,
) {
    val id: String
        get() = key

    internal object Serializer : HandWrittenCodable<LabOverviewCategory>("LabOverviewCategory") {
        override fun init(c: KeyedDecodingContainer) = LabOverviewCategory(
            key = c.decode<String>("key"),
            label = c.decode<String>("label"),
            markerKeys = tryOrNull { c.decodeIfPresent<List<String>>("markerKeys") }.orEmpty(),
            counts = tryOrNull { c.decodeIfPresent<LabOverviewCategoryCounts>("counts") } ?: LabOverviewCategoryCounts(),
            status = tryOrNull { c.decodeIfPresent<LabRangeStatus>("status") } ?: LabRangeStatus.unknown,
        )

        override fun encode(value: LabOverviewCategory, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encode(value.label, "label")
            c.encode(value.markerKeys, "markerKeys")
            c.encode(value.counts, "counts")
            c.encode(value.status, "status")
        }
    }
}

/**
 * [key] is `bm:<biomarkerId>`, or `analyte:<name>` for readings without a
 * marker. [trend] holds the newest values, the oldest first, null for one in words.
 */
@Serializable(with = LabOverviewMarker.Serializer::class)
data class LabOverviewMarker(val key: String, val count: Int, val trend: List<Double?> = emptyList(), val latest: LabResultDTO) {
    val id: String
        get() = key

    val biomarkerId: String?
        get() = if (key.startsWith("bm:")) key.drop(3).ifEmpty { null } else null

    internal object Serializer : HandWrittenCodable<LabOverviewMarker>("LabOverviewMarker") {
        override fun init(c: KeyedDecodingContainer) = LabOverviewMarker(
            key = c.decode<String>("key"),
            latest = c.decode<LabResultDTO>("latest"),
            count = tryOrNull { c.decodeIfPresent<Int>("count") } ?: 1,
            trend = tryOrNull { c.decodeIfPresent<List<Double?>>("trend") }.orEmpty(),
        )

        override fun encode(value: LabOverviewMarker, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encode(value.count, "count")
            c.encode(value.trend, "trend")
            c.encode(value.latest, "latest")
        }
    }
}

/** `POST /api/labs/restore` */
@Serializable(with = RestoreLabResultsResponse.Serializer::class)
data class RestoreLabResultsResponse(val restored: Int) {
    internal object Serializer : HandWrittenCodable<RestoreLabResultsResponse>("RestoreLabResultsResponse") {
        override fun init(c: KeyedDecodingContainer) = RestoreLabResultsResponse(restored = c.decodeIfPresent<Int>("restored") ?: 0)
    }
}

/** The answer of a delete. */
@Serializable(with = DeletedFlagResponse.Serializer::class)
data class DeletedFlagResponse(val deleted: Boolean) {
    internal object Serializer : HandWrittenCodable<DeletedFlagResponse>("DeletedFlagResponse") {
        override fun init(c: KeyedDecodingContainer) = DeletedFlagResponse(deleted = c.decodeIfPresent<Boolean>("deleted") ?: false)
    }
}

/** A reading as the list shows it, for one that was opened from another record before the list was read. */
fun LabResultDTO(detail: LabResultDetailDTO): LabResultDTO = LabResultDTO(
    id = detail.id, biomarkerId = detail.biomarkerId, panel = detail.panel, analyte = detail.analyte, value = detail.value, valueText = detail.valueText, unit = detail.unit,
    referenceLow = detail.referenceLow, referenceHigh = detail.referenceHigh, takenAt = detail.takenAt, source = detail.source, hasNote = !detail.note.isNullOrEmpty(),
    rangeStatus = detail.rangeStatus,
    createdAt = detail.createdAt, updatedAt = detail.updatedAt, converted = detail.converted, sourceValue = detail.sourceValue, sourceUnit = detail.sourceUnit,
    printedReferenceText = detail.printedReferenceText,
    unitMissing = detail.unitMissing,
)

// omitted: FailableMarker, FailableCategory, marker, category: `decodeLossyArray` skips what it cannot read
