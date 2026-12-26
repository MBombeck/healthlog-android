package dev.healthlog.android.models

import dev.healthlog.android.util.LocaleFormats
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10

/**
 * With how many digits a recorded number is printed, by the rule of the
 * server: a stored value keeps every digit it holds, so 0.004 is not "0". One
 * the server converted keeps as many significant digits as the printed figure
 * had, at least three and never fewer than stand before its point.
 */
object RecordedNumber {
    /** Read back at these, binary noise goes and nothing a person typed does. */
    const val storedSignificantDigits = 12
    const val convertedMinSignificantDigits = 3
    const val maxFractionDigits = 20

    /** The most digits a bound somebody printed carries. */
    const val printedLimitDigits = 6

    data class Precision(val value: Double, val fractionDigits: Int)

    /** [printed] is the figure on the report when [value] was converted from it. */
    fun precision(value: Double, printed: Double? = null): Precision {
        if (!value.isFinite() || value == 0.0) return Precision(value, 0)
        var significant = storedSignificantDigits
        if (printed != null && printed.isFinite() && printed != 0.0) {
            val integerDigits = maxOf(1, shape(value).exponent + 1)
            significant = maxOf(shape(printed).digits, convertedMinSignificantDigits, integerDigits)
        }
        return precision(value, significantDigits = significant)
    }

    internal fun precision(value: Double, significantDigits: Int): Precision {
        val rounded = rounding(value, significantDigits = significantDigits)
        val (digits, exponent) = shape(rounded)
        return Precision(rounded, (digits - 1 - exponent).coerceIn(0, maxFractionDigits))
    }

    /**
     * A limit beside a recorded number, with every digit it was given: "≤ 0.014"
     * next to 0.013. One the server converted has no such digits (200 mg/dL is
     * 5.17196793 mmol/L); it reads like a computed figure.
     */
    fun limitText(value: Double, fractionDigits: Int = 2, locale: Locale = Locale.getDefault()): String =
        if (!value.isFinite() || value == 0.0 || shape(rounding(value, storedSignificantDigits)).digits <= printedLimitDigits) {
            text(value, locale = locale)
        } else {
            statisticText(value, fractionDigits = fractionDigits, locale = locale)
        }

    fun text(value: Double, printed: Double? = null, locale: Locale = Locale.getDefault()): String {
        val (rounded, fractionDigits) = precision(value, printed)
        return LocaleFormats.current.number(rounded, fractionDigits, fractionDigits, locale)
    }

    /** A mean or a median: [fractionDigits] at most, and as many more as three significant digits need. */
    fun statisticText(value: Double, fractionDigits: Int, locale: Locale = Locale.getDefault()): String {
        var upper = maxOf(0, fractionDigits)
        if (value.isFinite() && value != 0.0) {
            val exponent = floor(log10(abs(value))).toInt()
            upper = minOf(maxFractionDigits, maxOf(upper, convertedMinSignificantDigits - 1 - exponent))
        }
        return LocaleFormats.current.number(value, 0, upper, locale)
    }

    /** `.number.precision(.significantDigits(1 ... maximum))` */
    fun significantDigitsText(value: Double, maximum: Int, locale: Locale): String {
        if (!value.isFinite() || value == 0.0) return LocaleFormats.current.number(value, 0, 0, locale)
        val rounded = rounding(value, significantDigits = maximum)
        return LocaleFormats.current.number(rounded, 0, maxOf(0, maximum - 1 - shape(rounded).exponent), locale)
    }

    private fun rounding(value: Double, significantDigits: Int): Double =
        BigDecimal(value).round(MathContext(maxOf(1, significantDigits), RoundingMode.HALF_EVEN)).toDouble()

    private data class Shape(val digits: Int, val exponent: Int)

    /** Significant digits and decimal exponent, from the shortest spelling that reads back as the same value. */
    private fun shape(number: Double): Shape {
        val shortest = BigDecimal(abs(number).toString()).stripTrailingZeros()
        if (shortest.signum() == 0) return Shape(1, 0)
        return Shape(shortest.precision(), shortest.precision() - shortest.scale() - 1)
    }
}
