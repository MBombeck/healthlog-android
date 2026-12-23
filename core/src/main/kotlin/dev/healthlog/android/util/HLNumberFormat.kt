package dev.healthlog.android.util

import java.util.Locale

/** Numbers and percentages the way iOS writes them. */
object HLNumberFormat {
    fun decimal(value: Double, fractionDigits: Int, locale: Locale = Locale.getDefault()): String =
        LocaleFormats.current.number(value, fractionDigits, fractionDigits, locale)

    /** Swift: `decimal(_:maximumFractionDigits:)`. */
    fun decimalMaximumFractionDigits(value: Double, maximumFractionDigits: Int, locale: Locale = Locale.getDefault()): String =
        LocaleFormats.current.number(value, 0, maxOf(0, maximumFractionDigits), locale)

    const val narrowNoBreakSpace = " "

    fun percentValue(ofFraction: Double): Int {
        if (!ofFraction.isFinite()) return 0
        return (ofFraction * 100).rounded().toInt()
    }

    /** Swift: `percent(fraction:)`. */
    fun percentFraction(fraction: Double, locale: Locale = Locale.getDefault()): String =
        percent(percentValue(ofFraction = fraction), locale)

    fun percent(value: Int, locale: Locale = Locale.getDefault()): String =
        percentFormattedNumber(LocaleFormats.current.number(value.toDouble(), 0, 0, locale), locale)

    fun percent(value: Double, fractionDigits: Int = 0, locale: Locale = Locale.getDefault()): String =
        percentFormattedNumber(LocaleFormats.current.number(value, fractionDigits, fractionDigits, locale), locale)

    /** Swift: `percent(formattedNumber:)`. The number keeps its digits; the language places the sign. */
    fun percentFormattedNumber(number: String, locale: Locale = Locale.getDefault()): String {
        val one = LocaleFormats.current.number(1.0, 0, 0, locale)
        val pattern = LocaleFormats.current.onePercent(locale).replace(" ", narrowNoBreakSpace)
        if (one !in pattern) return number + narrowNoBreakSpace + "%"
        return pattern.replaceFirst(one, number)
    }

    fun range(lower: String, upper: String): String = localized("%@ to %@", lower, upper)
}
