package dev.healthlog.android.models

import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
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
) {
    /** The server's name, else the app's own for the code, else the code as words: the line is part of what the person takes. */
    val displayName: String
        get() {
            label?.takeIf { it.trimmingWhitespaces().isNotEmpty() }?.let { return it }
            val code = NutrientCode.tolerant(nutrient)
            return if (code == NutrientCode.unknown) ServerName.readable(nutrient) else NutrientDisplay.name(code)
        }

    /** "25 µg", or "25 µg (1.000 IE)" when it was entered in another unit. */
    fun amountText(locale: Locale = Locale.getDefault()): String {
        val canonical = NutrientDisplay.formattedIngredient(amountPerUnit, unit, locale)
        if (enteredAmount == null || enteredUnit.isNullOrEmpty() || enteredUnit == unit) return canonical
        return "$canonical (${NutrientDisplay.formattedIngredient(enteredAmount, enteredUnit, locale)})"
    }
}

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
// omitted: Lossy: a JSON tree has no read position to move past a broken element
// omitted: line: `decodeLossyArray` does it
