package dev.healthlog.android.designsystem

import android.icu.number.NumberFormatter
import android.icu.number.Precision
import android.icu.text.DateFormat
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone
import android.os.Build
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** The app's formats: Android's own ICU, on the phone and under Robolectric alike. */
object IcuFormats : LocaleFormats {
    /**
     * `NumberFormatter` is the ICU interface iOS formats with. It knows that
     * Spanish, Italian and Polish leave four digits together: "1234", but
     * "12.345". Android 9 and 10 only have the older one, which writes "1.234".
     */
    override fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        format(value, minimumFractionDigits, maximumFractionDigits, locale)

    override fun ungroupedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        format(value, minimumFractionDigits, maximumFractionDigits, locale, grouping = false)

    override fun signedNumber(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        format(value, minimumFractionDigits, maximumFractionDigits, locale, signed = true)

    private fun format(
        value: Double,
        minimumFractionDigits: Int,
        maximumFractionDigits: Int,
        locale: Locale,
        grouping: Boolean = true,
        signed: Boolean = false,
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var formatter = NumberFormatter.withLocale(locale)
                .precision(Precision.minMaxFraction(minimumFractionDigits, maximumFractionDigits))
            if (!grouping) formatter = formatter.grouping(NumberFormatter.GroupingStrategy.OFF)
            if (signed) formatter = formatter.sign(NumberFormatter.SignDisplay.EXCEPT_ZERO)
            return AppleSpelling.number(formatter.format(value).toString(), locale)
        }
        val text = NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
            it.isGroupingUsed = grouping
        }.format(value)
        return AppleSpelling.number(if (signed && value > 0 && text.any { it in '1'..'9' }) "+$text" else text, locale)
    }

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String {
        val format = DateFormat.getInstanceForSkeleton(skeleton, locale)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        return AppleSpelling.date(format.format(Date.from(instant)), skeleton, locale)
    }

    override fun time(instant: Instant, withSeconds: Boolean, locale: Locale, zone: ZoneId): String {
        val format = DateFormat.getTimeInstance(if (withSeconds) DateFormat.MEDIUM else DateFormat.SHORT, locale)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        return AppleSpelling.time(format.format(Date.from(instant)), locale)
    }

    override fun duration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String {
        val measure = when (unit) {
            LocaleFormats.DurationUnit.hours -> MeasureUnit.HOUR
            LocaleFormats.DurationUnit.minutes -> MeasureUnit.MINUTE
        }
        val text = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).format(Measure(amount, measure))
        return AppleSpelling.duration(text, locale)
    }
}

/**
 * Both systems format with ICU, but Apple ships a few words and signs of its
 * own. The app writes them as the iPhone does. What differs was measured, not
 * guessed: `CoreFormatVectorTest` compares fourteen languages and regions.
 */
private object AppleSpelling {
    /** Switzerland: 1'234 with the typewriter's sign. */
    fun number(text: String, locale: Locale): String = if (locale.country == "CH") text.replace('\u2019', '\'') else text

    fun time(text: String, locale: Locale): String {
        // One kind of gap in a time, the narrow one.
        val narrow = text.replace('\u00a0', '\u202f')
        if (locale.language != "es") return narrow
        // Spanish never pads the hour, and Mexico writes "am" without dots.
        val unpadded = if (narrow.length > 1 && narrow[0] == '0' && narrow[1].isDigit()) narrow.drop(1) else narrow
        return if (locale.country == "MX") unpadded.replace("a.m.", "am").replace("p.m.", "pm") else unpadded
    }

    /** English says "Nov 30 at 11:00" where ICU puts a comma, and writes the short year without an apostrophe. */
    fun date(text: String, skeleton: String, locale: Locale): String {
        val timed = if ('j' in skeleton) time(text.replace(Regex("[ \\u00a0](AM|PM|am|pm)\\b"), "\u202f$1"), locale) else text
        if (locale.language != "en") return timed
        val joined = if ("MMM" in skeleton) timed.replace(Regex(", (?=\\d{1,2}:\\d{2})"), " at ") else timed
        return if ("yy" in skeleton && "yyyy" !in skeleton) joined.replace("\u2019", "") else joined
    }

    /** British minutes stay "min" whatever their number, hours do not. */
    fun duration(text: String, locale: Locale): String =
        if (locale.language == "en" && locale.country == "GB") text.replace("mins", "min") else text
}
