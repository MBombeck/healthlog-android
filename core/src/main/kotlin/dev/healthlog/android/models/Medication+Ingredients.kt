package dev.healthlog.android.models

import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/** One line of a composition: what one tablet or capsule contains. Nothing here converts or sums. */
@Serializable
data class MedicationIngredient(
    /** The code of the nutrient catalogue. */
    val nutrient: String,
    val amountPerUnit: Double,
    /** `mg`, `ug` or `ml`. */
    val unit: String,
    /** The amount as entered, when that was in another unit. */
    val enteredAmount: Double? = null,
    val enteredUnit: String? = null,
    /** The name in the account's language. */
    val label: String? = null,
)

/** A line without code, amount or unit is left out; anything that is no list is empty. */
@Serializable(with = MedicationIngredients.Serializer::class)
data class MedicationIngredients(val items: List<MedicationIngredient>) {
    object Serializer : KSerializer<MedicationIngredients> {
        private val list = ListSerializer(MedicationIngredient.serializer())
        override val descriptor = list.descriptor
        override fun deserialize(decoder: Decoder): MedicationIngredients {
            val input = decoder as JsonDecoder
            val rows = input.decodeJsonElement() as? JsonArray ?: return MedicationIngredients(emptyList())
            return MedicationIngredients(
                rows.mapNotNull { tryOrNull { input.json.decodeFromJsonElement(MedicationIngredient.serializer(), it) } }
                    .filter { it.nutrient.isNotEmpty() && it.unit.isNotEmpty() },
            )
        }

        override fun serialize(encoder: Encoder, value: MedicationIngredients) = list.serialize(encoder, value.items)
    }
}

/** Null when there is nothing to show: a list row, an older server, no composition. */
val Medication.compositionLines: List<MedicationIngredient>?
    get() = ingredients?.items?.ifEmpty { null }

/** Whether a composition is stored: tells a failed read from a medication without one. */
val Medication.expectsComposition: Boolean
    get() = hasIngredients == true || compositionLines != null
// omitted: displayName, amountText: need the names of the nutrients, with the nutrition package
// omitted: Lossy: a JSON tree has no read position to move past a broken element
// omitted: line: `decodeLossyArray` does it
