package dev.healthlog.android.models.records

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

// What `/api/family-history` reads and takes: one condition of one relative.

@Serializable(with = FamilyRelationship.Serializer::class)
enum class FamilyRelationship(override val rawValue: String) : RawRepresentable {
    mother("MOTHER"),
    father("FATHER"),
    sister("SISTER"),
    brother("BROTHER"),
    daughter("DAUGHTER"),
    son("SON"),
    grandmotherMaternal("GRANDMOTHER_MATERNAL"),
    grandfatherMaternal("GRANDFATHER_MATERNAL"),
    grandmotherPaternal("GRANDMOTHER_PATERNAL"),
    grandfatherPaternal("GRANDFATHER_PATERNAL"),
    aunt("AUNT"),
    uncle("UNCLE"),
    cousin("COUSIN"),
    halfSibling("HALF_SIBLING"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    object Serializer : TolerantServerEnum<FamilyRelationship>(FamilyRelationship.entries, unknownFallback = other, wireVocabulary = "FamilyRelationship")
}

@Serializable(with = FamilyHistoryEntryDTO.Serializer::class)
data class FamilyHistoryEntryDTO(
    val id: String,
    val relationship: FamilyRelationship,
    val condition: String,
    /** In years, 0 to 120. */
    val ageAtOnset: Int?,
    val note: String?,
    val createdAt: String,
    val updatedAt: String,
) {
    internal object Serializer : HandWrittenCodable<FamilyHistoryEntryDTO>("FamilyHistoryEntryDTO") {
        override fun init(c: KeyedDecodingContainer) = FamilyHistoryEntryDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            relationship = c.decodeIfPresent<FamilyRelationship>("relationship") ?: FamilyRelationship.other,
            condition = c.decodeIfPresent<String>("condition") ?: "",
            ageAtOnset = c.decodeIfPresent<Int>("ageAtOnset"),
            note = c.decodeIfPresent<String>("note"),
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
        )

        override fun encode(value: FamilyHistoryEntryDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.relationship, "relationship")
            c.encode(value.condition, "condition")
            c.encodeIfPresent(value.ageAtOnset, "ageAtOnset")
            c.encodeIfPresent(value.note, "note")
            c.encode(value.createdAt, "createdAt")
            c.encode(value.updatedAt, "updatedAt")
        }
    }
}

/** `POST /api/family-history`. */
@Serializable
data class FamilyHistoryCreate(
    val relationship: FamilyRelationship,
    val condition: String,
    val ageAtOnset: Int? = null,
    val note: String? = null,
)

/** `PATCH /api/family-history/{id}`. */
@Serializable(with = FamilyHistoryPatch.Serializer::class)
data class FamilyHistoryPatch(
    val relationship: RecordPatchField<FamilyRelationship> = RecordPatchField.Unchanged,
    val condition: RecordPatchField<String> = RecordPatchField.Unchanged,
    val ageAtOnset: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    internal object Serializer : HandWrittenCodable<FamilyHistoryPatch>("FamilyHistoryPatch") {
        override fun init(c: KeyedDecodingContainer) = FamilyHistoryPatch(
            relationship = RecordPatchField.decode(from = c, forKey = "relationship"),
            condition = RecordPatchField.decode(from = c, forKey = "condition"),
            ageAtOnset = RecordPatchField.decode(from = c, forKey = "ageAtOnset"),
            note = RecordPatchField.decode(from = c, forKey = "note"),
        )

        override fun encode(value: FamilyHistoryPatch, c: KeyedEncodingContainer) {
            value.relationship.encode(into = c, forKey = "relationship")
            value.condition.encode(into = c, forKey = "condition")
            value.ageAtOnset.encode(into = c, forKey = "ageAtOnset")
            value.note.encode(into = c, forKey = "note")
        }
    }
}
