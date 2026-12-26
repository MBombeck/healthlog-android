package dev.healthlog.android.models.documents

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Any JSON at all. The fields of a fact differ by its type, and one nobody foresaw must not break it. */
typealias HLJSONValue = JsonElement

/** A single value as text. Null for a list, an object and nothing. */
val HLJSONValue.displayString: String?
    get() {
        val scalar = this as? JsonPrimitive ?: return null
        if (scalar is JsonNull) return null
        if (scalar.isString) return scalar.content
        val number = scalar.content.toDoubleOrNull() ?: return scalar.content
        return if (number == number.rounded()) number.toLong().toString() else number.swiftDescription()
    }

val HLJSONValue.stringValue: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

val HLJSONValue.numberValue: Double?
    get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

/** What a fact is about. A class this app does not know counts as nothing, least of all as a lab value. */
@Serializable(with = ExtractedFactType.Serializer::class)
enum class ExtractedFactType(override val rawValue: String) : RawRepresentable {
    condition("CONDITION"),
    observation("OBSERVATION"),
    medicationStatement("MEDICATION_STATEMENT"),
    unknown("UNKNOWN"),
    ;

    object Serializer : TolerantServerEnum<ExtractedFactType>(ExtractedFactType.entries, unknownFallback = unknown, wireVocabulary = "ExtractedFactType")
}

@Serializable(with = ExtractedFactStatus.Serializer::class)
enum class ExtractedFactStatus(override val rawValue: String) : RawRepresentable {
    pending("PENDING"),
    approved("APPROVED"),
    rejected("REJECTED"),
    ;

    object Serializer : TolerantServerEnum<ExtractedFactStatus>(ExtractedFactStatus.entries, unknownFallback = pending)
}

/**
 * Where it was read. [sourceText] is the document's own words only where
 * [anchored] is true. Otherwise (a page read as a picture, words the server did
 * not find) the value has to be compared with the document itself.
 */
@Serializable(with = ExtractedFactProvenance.Serializer::class)
data class ExtractedFactProvenance(val sourceText: String, val anchored: Boolean, val page: Int?, val confidence: Double) {
    internal object Serializer : HandWrittenCodable<ExtractedFactProvenance>("ExtractedFactProvenance") {
        override fun init(c: KeyedDecodingContainer) = ExtractedFactProvenance(
            sourceText = c.decodeIfPresent<String>("sourceText") ?: "",
            // An answer that does not say it was found has not shown it.
            anchored = c.decodeIfPresent<Boolean>("anchored") ?: false,
            page = c.decodeIfPresent<Int>("page"),
            confidence = c.decodeIfPresent<Double>("confidence") ?: 0.0,
        )
    }
}

/** A marker the server offers for a lab value whose name it could not place. */
@Serializable
data class ExtractedFactSuggestion(val biomarkerId: String)

/** Something the document says. Said, never interpreted. [needsReview]: too unsure to be taken over unseen. */
@Serializable(with = ExtractedFact.Serializer::class)
data class ExtractedFact(
    val id: String,
    val factType: ExtractedFactType,
    val status: ExtractedFactStatus,
    val confidence: Double,
    val needsReview: Boolean,
    val data: Map<String, HLJSONValue>,
    val provenance: ExtractedFactProvenance?,
    val committedRecordId: String?,
    val committedRecordType: String?,
    /** The marker a confirm would file this lab value under, by the name on the document. Null when a new one would be made. */
    val biomarkerId: String? = null,
    /** The markers to choose from where the name matched none. */
    val suggestions: List<ExtractedFactSuggestion> = emptyList(),
    /**
     * The server says where this lab value would go, so it also takes another
     * marker with the decision. One before 1.43 leaves the field out and drops a
     * chosen marker without a word.
     */
    val takesMarker: Boolean = true,
) {
    /** The words of the document it was read from, where the server found them there. */
    val quote: String?
        get() = provenance?.takeIf { it.anchored }?.sourceText?.ifEmpty { null }

    val summaryLabel: String?
        get() = data["label"]?.displayString?.ifEmpty { null } ?: data["name"]?.displayString?.ifEmpty { null }
            ?: provenance?.sourceText?.ifEmpty { null }

    internal object Serializer : HandWrittenCodable<ExtractedFact>("ExtractedFact") {
        override fun init(c: KeyedDecodingContainer) = ExtractedFact(
            id = c.decodeIfPresent<String>("id") ?: "",
            factType = c.decodeIfPresent<ExtractedFactType>("factType") ?: ExtractedFactType.unknown,
            status = c.decodeIfPresent<ExtractedFactStatus>("status") ?: ExtractedFactStatus.pending,
            confidence = c.decodeIfPresent<Double>("confidence") ?: 0.0,
            needsReview = c.decodeIfPresent<Boolean>("needsReview") ?: false,
            data = c.decodeIfPresent<Map<String, HLJSONValue>>("data").orEmpty(),
            provenance = c.decodeIfPresent<ExtractedFactProvenance>("provenance"),
            committedRecordId = c.decodeIfPresent<String>("committedRecordId"),
            committedRecordType = c.decodeIfPresent<String>("committedRecordType"),
            // Help for the review only: a wrong type costs the help, not the fact.
            biomarkerId = tryOrNull { c.decodeIfPresent<String>("biomarkerId") },
            suggestions = tryOrNull { c.decodeIfPresent<List<ExtractedFactSuggestion>>("suggestions") }.orEmpty(),
            takesMarker = c.contains("biomarkerId"),
        )
    }
}

// omitted: string, number, bool, object, array, null: the cases of JsonElement
