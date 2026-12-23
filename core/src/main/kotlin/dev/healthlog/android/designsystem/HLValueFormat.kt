package dev.healthlog.android.designsystem

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

/** The units values are shown in. One the app does not know is shown as it came. */
sealed interface HLUnit {
    data object Plain : HLUnit

    data object Percent : HLUnit

    data object Kilograms : HLUnit

    data object Pounds : HLUnit

    data object MillimetersOfMercury : HLUnit

    data object BeatsPerMinute : HLUnit

    data object Milliseconds : HLUnit

    data object Celsius : HLUnit

    data object Fahrenheit : HLUnit

    data object MilligramsPerDeciliter : HLUnit

    data object MillimolesPerLiter : HLUnit

    data object Kilocalories : HLUnit

    data object Steps : HLUnit

    data object Minutes : HLUnit

    data object Hours : HLUnit

    data object Meters : HLUnit

    data object Kilometers : HLUnit

    data object Centimeters : HLUnit

    data object MetersPerSecond : HLUnit

    data object Milliliters : HLUnit

    data object Milligrams : HLUnit

    data class Custom(val text: String) : HLUnit

    /** What stands after the number, null for a bare one. */
    val symbol: String?
        get() = when (this) {
            is Plain -> null
            is Percent -> "%"
            is Kilograms -> "kg"
            is Pounds -> "lb"
            is MillimetersOfMercury -> "mmHg"
            is BeatsPerMinute -> "bpm"
            is Milliseconds -> "ms"
            is Celsius -> "°C"
            is Fahrenheit -> "°F"
            is MilligramsPerDeciliter -> "mg/dL"
            is MillimolesPerLiter -> "mmol/L"
            is Kilocalories -> "kcal"
            is Steps -> localized("steps")
            is Minutes -> localized("min")
            is Hours -> localized("unit.hours.short")
            is Meters -> "m"
            is Kilometers -> "km"
            is Centimeters -> "cm"
            is MetersPerSecond -> "m/s"
            is Milliliters -> "ml"
            is Milligrams -> "mg"
            is Custom -> text.ifEmpty { null }
        }

    companion object {
        /** Swift: `init(symbol:)`. */
        fun of(symbol: String): HLUnit {
            val trimmed = symbol.trimmingWhitespaces()
            return known[trimmed] ?: if (trimmed.isEmpty()) Plain else Custom(trimmed)
        }

        private val known: Map<String, HLUnit> = mapOf(
            "%" to Percent,
            "kg" to Kilograms,
            "lb" to Pounds,
            "mmHg" to MillimetersOfMercury,
            "bpm" to BeatsPerMinute,
            "ms" to Milliseconds,
            "°C" to Celsius,
            "°F" to Fahrenheit,
            "mg/dL" to MilligramsPerDeciliter,
            "mmol/L" to MillimolesPerLiter,
            "kcal" to Kilocalories,
            "steps" to Steps,
            "min" to Minutes,
            "h" to Hours,
            "m" to Meters,
            "km" to Kilometers,
            "cm" to Centimeters,
            "m/s" to MetersPerSecond,
            "ml" to Milliliters,
            "mL" to Milliliters,
            "mg" to Milligrams,
        )
    }
}

/** The number and what stands around it, so a view can set the number larger. */
data class HLValueParts(val leading: String, val number: String, val trailing: String) {
    val joined: String
        get() = leading + number + trailing
}

/** A number with its unit, the same way everywhere: a narrow gap that never breaks, the percent sign where the language puts it. */
object HLValueFormat {
    const val placeholder = "—"

    /** None for a whole number, else one. */
    val defaultFractionDigits = 0..1

    /** [placeholder] without a value. */
    fun string(value: Double?, unit: HLUnit, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String {
        if (value == null) return placeholder
        return parts(value, unit = unit, fractionDigits = fractionDigits, locale = locale).joined
    }

    /** Without [grouping] "8000" stays as it would be typed: "8.000" reads back as eight. */
    fun number(value: Double, fractionDigits: IntRange? = null, grouping: Boolean = true, locale: Locale = Locale.getDefault()): String {
        val digits = fractionDigits ?: defaultFractionDigits
        val formats = LocaleFormats.current
        return if (grouping) {
            formats.number(value, digits.first, digits.last, locale)
        } else {
            formats.ungroupedNumber(value, digits.first, digits.last, locale)
        }
    }

    /** "+1,2", "-0,4", and a bare "0" where nothing changed. */
    fun signedNumber(value: Double, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String {
        val digits = fractionDigits ?: defaultFractionDigits
        return LocaleFormats.current.signedNumber(value, digits.first, digits.last, locale)
    }

    /** "128/82 mmHg" */
    fun pair(
        first: Double,
        second: Double,
        unit: HLUnit,
        fractionDigits: IntRange? = null,
        locale: Locale = Locale.getDefault(),
    ): String = pairParts(first, second, unit = unit, fractionDigits = fractionDigits, locale = locale).joined

    /** "60 bis 100 bpm" */
    fun range(
        lower: Double,
        upper: Double,
        unit: HLUnit,
        fractionDigits: IntRange? = null,
        locale: Locale = Locale.getDefault(),
    ): String = rangeParts(lower, upper, unit = unit, fractionDigits = fractionDigits, locale = locale).joined

    /** "+1,2 kg" */
    fun delta(value: Double, unit: HLUnit, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String =
        deltaParts(value, unit = unit, fractionDigits = fractionDigits, locale = locale).joined

    fun parts(value: Double, unit: HLUnit, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): HLValueParts =
        parts(formatted = number(value, fractionDigits = fractionDigits, locale = locale), unit = unit, locale = locale)

    fun pairParts(
        first: Double,
        second: Double,
        unit: HLUnit,
        fractionDigits: IntRange? = null,
        locale: Locale = Locale.getDefault(),
    ): HLValueParts {
        val numbers = listOf(first, second).map { number(it, fractionDigits = fractionDigits, locale = locale) }
        return parts(formatted = numbers.joinToString(pairSeparator), unit = unit, locale = locale)
    }

    fun rangeParts(
        lower: Double,
        upper: Double,
        unit: HLUnit,
        fractionDigits: IntRange? = null,
        locale: Locale = Locale.getDefault(),
    ): HLValueParts {
        val span = HLNumberFormat.range(
            number(lower, fractionDigits = fractionDigits, locale = locale),
            number(upper, fractionDigits = fractionDigits, locale = locale),
        )
        return parts(formatted = span, unit = unit, locale = locale)
    }

    fun deltaParts(value: Double, unit: HLUnit, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): HLValueParts =
        parts(formatted = signedNumber(value, fractionDigits = fractionDigits, locale = locale), unit = unit, locale = locale)

    const val pairSeparator = "/"

    private fun parts(formatted: String, unit: HLUnit, locale: Locale): HLValueParts {
        val symbol = unit.symbol ?: return HLValueParts(leading = "", number = formatted, trailing = "")
        if (unit != HLUnit.Percent) {
            return HLValueParts(leading = "", number = formatted, trailing = HLNumberFormat.narrowNoBreakSpace + symbol)
        }
        val whole = HLNumberFormat.percentFormattedNumber(formatted, locale)
        val start = whole.indexOf(formatted)
        if (start < 0) return HLValueParts(leading = "", number = whole, trailing = "")
        return HLValueParts(
            leading = whole.substring(0, start),
            number = formatted,
            trailing = whole.substring(start + formatted.length),
        )
    }
}
