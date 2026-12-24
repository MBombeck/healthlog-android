package dev.healthlog.android.models

import kotlinx.serialization.SerializationException
import kotlinx.serialization.encoding.Encoder

/**
 * A code this app does not know keeps its row, with its unit and its amount,
 * and the row is named by the code itself. It gets no reference and no place in
 * a total: the app knows how much, but not of what.
 */
object NutrientCodeSerializer : TolerantServerEnum<NutrientCode>(
    NutrientCode.entries,
    unknownFallback = NutrientCode.unknown,
    wireVocabulary = "nutrient code",
) {
    /** The server has no such code. */
    override fun serialize(encoder: Encoder, value: NutrientCode) {
        if (value == NutrientCode.unknown) throw SerializationException("NutrientCode.unknown is only read and must never be sent")
        super.serialize(encoder, value)
    }
}

/** Swift: `init(tolerant:)`. For those who keep the raw code beside it. */
fun NutrientCode.Companion.tolerant(raw: String): NutrientCode = NutrientCodeSerializer.of(wireValue = raw)

/** What the server can send. */
val NutrientCode.Companion.serverCases: List<NutrientCode>
    get() = NutrientCode.entries.filter { it != NutrientCode.unknown }

/** Whether a health store may send it. */
val NutrientCode.isSyncable: Boolean
    get() = this != NutrientCode.dha && this != NutrientCode.epa && this != NutrientCode.unknown
