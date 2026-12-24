package dev.healthlog.android.models.records

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

// What `/api/allergies` reads and takes. `reaction` and `note` arrive opened by
// the server: they go at the sign-out and stand in no log. A change is a PATCH
// whose fields can also be cleared, a delete is soft and cannot be taken back
// on the server.

@Serializable(with = AllergyCategory.Serializer::class)
enum class AllergyCategory(override val rawValue: String) : RawRepresentable {
    food("FOOD"),
    medication("MEDICATION"),
    environment("ENVIRONMENT"),
    biologic("BIOLOGIC"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    object Serializer : TolerantServerEnum<AllergyCategory>(AllergyCategory.entries, unknownFallback = other, wireVocabulary = "AllergyCategory")
}

@Serializable(with = AllergyType.Serializer::class)
enum class AllergyType(override val rawValue: String) : RawRepresentable {
    allergy("ALLERGY"),
    intolerance("INTOLERANCE"),
    ;

    val id: String
        get() = rawValue

    object Serializer : TolerantServerEnum<AllergyType>(AllergyType.entries, unknownFallback = allergy, wireVocabulary = "AllergyType")
}

@Serializable(with = AllergySeverity.Serializer::class)
enum class AllergySeverity(override val rawValue: String) : RawRepresentable {
    mild("MILD"),
    moderate("MODERATE"),
    severe("SEVERE"),

    /** A grade this app does not know. It claims nothing and is shown neutrally. */
    unknown("UNKNOWN"),
    ;

    val id: String
        get() = rawValue

    companion object {
        /** The grades a person can pick. */
        val allCases: List<AllergySeverity> = listOf(mild, moderate, severe)
    }

    object Serializer : TolerantServerEnum<AllergySeverity>(AllergySeverity.entries, unknownFallback = unknown, wireVocabulary = "AllergySeverity")
}

@Serializable(with = AllergyStatus.Serializer::class)
enum class AllergyStatus(override val rawValue: String) : RawRepresentable {
    active("ACTIVE"),
    inactive("INACTIVE"),
    resolved("RESOLVED"),

    /** A status this app does not know. */
    unknown("UNKNOWN"),
    ;

    val id: String
        get() = rawValue

    companion object {
        /** The statuses a person can pick. */
        val allCases: List<AllergyStatus> = listOf(active, inactive, resolved)
    }

    object Serializer : TolerantServerEnum<AllergyStatus>(AllergyStatus.entries, unknownFallback = unknown, wireVocabulary = "AllergyStatus")
}

@Serializable(with = AllergyDTO.Serializer::class)
data class AllergyDTO(
    val id: String,
    val substance: String,
    val category: AllergyCategory,
    val type: AllergyType,
    val severity: AllergySeverity?,
    val status: AllergyStatus,
    /** A moment, null when nobody knows since when. */
    val onsetAt: String?,
    val reaction: String?,
    val note: String?,
    val createdAt: String,
    val updatedAt: String,
) {
    internal object Serializer : HandWrittenCodable<AllergyDTO>("AllergyDTO") {
        override fun init(c: KeyedDecodingContainer) = AllergyDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            substance = c.decodeIfPresent<String>("substance") ?: "",
            category = c.decodeIfPresent<AllergyCategory>("category") ?: AllergyCategory.other,
            type = c.decodeIfPresent<AllergyType>("type") ?: AllergyType.allergy,
            severity = c.decodeIfPresent<AllergySeverity>("severity"),
            status = c.decodeIfPresent<AllergyStatus>("status") ?: AllergyStatus.unknown,
            onsetAt = c.decodeIfPresent<String>("onsetAt"),
            reaction = c.decodeIfPresent<String>("reaction"),
            note = c.decodeIfPresent<String>("note"),
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
        )

        override fun encode(value: AllergyDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.substance, "substance")
            c.encode(value.category, "category")
            c.encode(value.type, "type")
            c.encodeIfPresent(value.severity, "severity")
            c.encode(value.status, "status")
            c.encodeIfPresent(value.onsetAt, "onsetAt")
            c.encodeIfPresent(value.reaction, "reaction")
            c.encodeIfPresent(value.note, "note")
            c.encode(value.createdAt, "createdAt")
            c.encode(value.updatedAt, "updatedAt")
        }
    }
}

/** `POST /api/allergies`. What is null is left out, and the server takes its default. */
@Serializable
data class AllergyCreate(
    val substance: String,
    val category: AllergyCategory? = null,
    val type: AllergyType? = null,
    val severity: AllergySeverity? = null,
    val status: AllergyStatus? = null,
    val onsetAt: String? = null,
    val reaction: String? = null,
    val note: String? = null,
)

/** `PATCH /api/allergies/{id}`. The server refuses a key it does not know. */
@Serializable(with = AllergyPatch.Serializer::class)
data class AllergyPatch(
    val substance: RecordPatchField<String> = RecordPatchField.Unchanged,
    val category: RecordPatchField<AllergyCategory> = RecordPatchField.Unchanged,
    val type: RecordPatchField<AllergyType> = RecordPatchField.Unchanged,
    val severity: RecordPatchField<AllergySeverity> = RecordPatchField.Unchanged,
    val status: RecordPatchField<AllergyStatus> = RecordPatchField.Unchanged,
    val onsetAt: RecordPatchField<String> = RecordPatchField.Unchanged,
    val reaction: RecordPatchField<String> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    internal object Serializer : HandWrittenCodable<AllergyPatch>("AllergyPatch") {
        override fun init(c: KeyedDecodingContainer) = AllergyPatch(
            substance = RecordPatchField.decode(from = c, forKey = "substance"),
            category = RecordPatchField.decode(from = c, forKey = "category"),
            type = RecordPatchField.decode(from = c, forKey = "type"),
            severity = RecordPatchField.decode(from = c, forKey = "severity"),
            status = RecordPatchField.decode(from = c, forKey = "status"),
            onsetAt = RecordPatchField.decode(from = c, forKey = "onsetAt"),
            reaction = RecordPatchField.decode(from = c, forKey = "reaction"),
            note = RecordPatchField.decode(from = c, forKey = "note"),
        )

        override fun encode(value: AllergyPatch, c: KeyedEncodingContainer) {
            value.substance.encode(into = c, forKey = "substance")
            value.category.encode(into = c, forKey = "category")
            value.type.encode(into = c, forKey = "type")
            value.severity.encode(into = c, forKey = "severity")
            value.status.encode(into = c, forKey = "status")
            value.onsetAt.encode(into = c, forKey = "onsetAt")
            value.reaction.encode(into = c, forKey = "reaction")
            value.note.encode(into = c, forKey = "note")
        }
    }
}
