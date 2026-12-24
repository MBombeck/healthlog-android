package dev.healthlog.android.util

import java.util.Locale

/**
 * A number a person typed. First as their language writes it, so "72,4" and
 * "1.234,5" are right in German, then with a point, so "72.4" is right there
 * too. Null when it is no number: the caller says so instead of losing it.
 *
 * iOS 1.7 asks the language first in every case, and it reads "0.125" as 125
 * in German. A group of thousands never begins with a zero, so behind one the
 * sign is the point, whichever of the two was typed.
 */
object LocaleDecimalParser {
    /** Nothing or only zeros before the first sign: "0.125", "00,5", ",125". */
    private val leadingZero = Regex("^[+-]?0*[.,]")
    private val invariantNumber = Regex("[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)([eE][+-]?[0-9]+)?")

    fun parse(text: String, locale: Locale = Locale.getDefault()): Double? {
        val trimmed = text.trimmingWhitespaces()
        if (trimmed.isEmpty()) return null
        if (leadingZero.containsMatchIn(trimmed)) return invariant(trimmed.replace(',', '.'))
        LocaleFormats.current.parseNumber(trimmed, locale)?.let { return it }
        invariant(trimmed)?.let { return it }
        // "1.000.000" must not become 1.0.
        val commaNormalized = trimmed.replace(',', '.')
        return if (commaNormalized.count { it == '.' } <= 1) invariant(commaNormalized) else null
    }

    /** `Double(text)`. Kotlin's would also take "1f", "NaN" and spaces. */
    private fun invariant(text: String): Double? = if (invariantNumber.matches(text)) text.toDoubleOrNull() else null
}

// omitted: formatter: `parseNumber` of LocaleFormats
