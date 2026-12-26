package dev.healthlog.android.util

import java.text.DecimalFormat
import java.text.NumberFormat
import java.text.ParsePosition
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Numbers and dates in the reader's language, behind an interface.
 *
 * iOS formats with ICU. `java.text` does not follow all of its rules, it
 * writes "1.234" instead of "1234" in Spanish, for one, and on the JVM of a
 * test it uses the JDK's own data. So the app and every capture install
 * `IcuFormats` (`:designsystem`), which reads the same ICU everywhere.
 */
interface LocaleFormats {
    fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String

    /** The same without grouping, for a number that is typed or read back as typed. */
    fun ungroupedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String

    /** The same with its sign in front, and none where nothing is left after rounding. */
    fun signedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String

    /** 0.01 as a percentage: shows where the language puts the sign. */
    fun onePercent(locale: Locale): String

    /** [skeleton] names the fields, as in `setLocalizedDateFormatFromTemplate`: "dMMM", "jm". The language orders them. */
    fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String

    /** The clock in the language's own short form, or in the one with seconds. */
    fun time(instant: Instant, withSeconds: Boolean, locale: Locale, zone: ZoneId): String

    /** "7 Std.", "12 min": a whole number of hours or minutes in the short words of the language. */
    fun duration(amount: Int, unit: DurationUnit, locale: Locale): String

    /** "7 Stunden", "30 Sekunden", "10 Jahre": the same in full words. */
    fun wideDuration(amount: Int, unit: DurationUnit, locale: Locale): String

    /** `TimeZone.localizedName(for: .generic)`: "Central European Time". Null where the device has no name. */
    fun genericZoneName(zone: ZoneId, locale: Locale): String? = null

    /** A number written as [locale] writes it, null for anything else. A sign that parts the thousands has to stand where it belongs. */
    fun parseNumber(text: String, locale: Locale): Double?

    /** "2, 3 and 5" */
    fun list(items: List<String>, locale: Locale): String

    /** "2, 3 or 5", for what is a choice: `.list(type: .or)`. */
    fun orList(items: List<String>, locale: Locale): String

    enum class DurationUnit { years, months, days, hours, minutes, seconds }

    companion object {
        @Volatile
        var current: LocaleFormats = JdkFormats
    }
}

/** Good enough for tests in which a format is not the subject. */
private object JdkFormats : LocaleFormats {
    override fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        format(minimumFractionDigits, maximumFractionDigits, locale).format(value)

    override fun ungroupedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        format(minimumFractionDigits, maximumFractionDigits, locale).also { it.isGroupingUsed = false }.format(value)

    override fun signedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String {
        val text = number(value, minimumFractionDigits, maximumFractionDigits, locale)
        return if (value > 0 && text.any { it in '1'..'9' }) "+$text" else text
    }

    private fun format(minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): NumberFormat =
        NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
        }

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String = needsIcu()

    override fun time(instant: Instant, withSeconds: Boolean, locale: Locale, zone: ZoneId): String = needsIcu()

    override fun duration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String = needsIcu()

    override fun wideDuration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String = needsIcu()

    override fun parseNumber(text: String, locale: Locale): Double? {
        val format = NumberFormat.getNumberInstance(locale) as DecimalFormat
        val point = format.decimalFormatSymbols.decimalSeparator
        val parts = format.decimalFormatSymbols.groupingSeparator
        // The Swiss apostrophe, as it is typed.
        val typed = if (parts == '\u2019') text.replace('\'', parts) else text
        val whole = typed.substringBefore(point).split(parts)
        if (whole.size > 1 && (whole.first().trimStart('-').length !in 1..3 || whole.drop(1).any { it.length != 3 })) return null
        val position = ParsePosition(0)
        return format.parse(typed, position)?.toDouble()?.takeIf { position.index == typed.length }
    }

    override fun list(items: List<String>, locale: Locale): String = items.joinToString(", ")

    override fun orList(items: List<String>, locale: Locale): String = list(items, locale)

    private fun needsIcu(): Nothing = error("Dates need ICU. Install IcuFormats, or run this test with Robolectric.")
}
