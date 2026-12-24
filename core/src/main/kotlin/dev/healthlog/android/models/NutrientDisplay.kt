package dev.healthlog.android.models

import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.util.Locale

/** How a nutrient and its amount are written. */
object NutrientDisplay {
    fun nameKey(`for`: NutrientCode): String = "nutrients.names.${`for`.rawValue}"

    fun name(`for`: NutrientCode): String = localized("nutrients.names.${`for`.rawValue}")

    /** A code this app has no name for is named by itself. "Unknown" twice would say less. */
    fun name(`for`: NutrientCode, rawCode: String): String = if (`for` == NutrientCode.unknown) rawCode else name(`for`)

    fun unitGlyph(wireUnit: String): String = if (wireUnit == "ug") "µg" else wireUnit

    /** "88 mg", "1,5 µg". Two decimals at most, and only below ten. */
    fun formatted(amount: Double, wireUnit: String, locale: Locale = Locale.getDefault()): String {
        val digits = if (amount < 10 && amount != amount.rounded()) 2 else 0
        return "${LocaleFormats.current.number(amount, 0, digits, locale)} ${unitGlyph(wireUnit)}"
    }

    /** Above 1 over the reference. Null without one. */
    fun progressFraction(amount: Double, reference: Double?): Double? = if (reference == null || reference <= 0) null else amount / reference

    /** Whether a missing reference may mean that the profile names no sex. Else the nutrient has none. */
    fun missingReferenceMeansNoSex(`for`: NutrientCode): Boolean = `for`.isSyncable && NutrientCatalog.macros.none { it.code == `for` }
}
