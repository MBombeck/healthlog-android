package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import kotlinx.serialization.Serializable

// Where an amount came from, and the most the server finds safe. Both are the
// server's: the app splits nothing and sets no limit.

/** In the order they are listed. */
enum class NutrientSource(override val rawValue: String) : RawRepresentable {
    appleHealth("APPLE_HEALTH"),
    manual("MANUAL"),
    supplement("SUPPLEMENT"),
    ;

    val displayName: String
        get() = localized("nutrients.source.$rawValue")
}

/** A source with nothing is missing. A word this app does not know, and what is no number, is passed over. */
@Serializable(with = NutrientAmountBySource.Serializer::class)
data class NutrientAmountBySource(val amounts: Map<String, Double>) {
    fun amount(source: NutrientSource): Double = amounts[source.rawValue] ?: 0.0

    data class Part(val source: NutrientSource, val amount: Double)

    /** Empty when it says no more than the total: a single source that is no supplement. */
    val visibleParts: List<Part>
        get() {
            val parts = NutrientSource.entries.map { Part(it, amount(it)) }.filter { it.amount > 0 }
            return if (parts.size < 2 && amount(NutrientSource.supplement) <= 0) emptyList() else parts
        }

    internal object Serializer : HandWrittenCodable<NutrientAmountBySource>("NutrientAmountBySource") {
        override fun init(c: KeyedDecodingContainer) = NutrientAmountBySource(
            c.values.keys.mapNotNull { key -> tryOrNull { c.decode<Double>(key) }?.takeIf { it.isFinite() }?.let { key to it } }.toMap(),
        )

        override fun encode(value: NutrientAmountBySource, c: KeyedEncodingContainer) {
            for ((source, amount) in value.amounts) c.encode(amount, source)
        }
    }
}

/** The most that is safe, and where that is written. */
@Serializable
data class NutrientUpperLimit(
    val value: Double,
    val unit: String,
    val scope: String? = null,
    /** The chemical form it is set for. */
    val form: String? = null,
    /** Shown word for word. */
    val source: String,
) {
    enum class Scope(override val rawValue: String) : RawRepresentable {
        total("total"),

        /** Only what comes from supplements. */
        supplemental("supplemental"),
    }

    /** A word this app does not know is taken for the total, which claims the least. */
    val resolvedScope: Scope
        get() = Scope.entries.fromRawValue(scope) ?: Scope.total

    val formSentenceKey: String?
        get() = when (form) {
            "retinol", "folic_acid", "magnesium_salts", "alpha_tocopherol" -> "nutrients.upperLimit.form.$form"
            else -> null
        }
}

/** With the international unit, which has a word of its own. */
fun NutrientDisplay.ingredientUnitGlyph(wireUnit: String): String =
    if (wireUnit == "IU") localized("nutrients.unit.IU") else unitGlyph(wireUnit)

/** Three decimals at most: 0.025 mg of a trace element is not 0. */
fun NutrientDisplay.formattedIngredient(amount: Double, wireUnit: String, locale: Locale = Locale.getDefault()): String =
    "${LocaleFormats.current.number(amount, 0, 3, locale)} ${ingredientUnitGlyph(wireUnit)}"

/** Only when the server says so. */
fun NutrientDisplay.upperLimitNote(above: Boolean?, limit: NutrientUpperLimit?, locale: Locale = Locale.getDefault()): String? {
    if (above != true || limit == null) return null
    val amount = formatted(amount = limit.value, wireUnit = limit.unit, locale = locale)
    val sentence = when (limit.resolvedScope) {
        NutrientUpperLimit.Scope.total -> localized("nutrients.upperLimit.above %@ %@", amount, limit.source)
        NutrientUpperLimit.Scope.supplemental -> localized("nutrients.upperLimit.aboveSupplemental %@ %@", amount, limit.source)
    }
    val formKey = limit.formSentenceKey ?: return sentence
    val form = localized("$formKey")
    return "$sentence $form"
}

// omitted: AnyKey: the keys of a JSON object are its keys here
