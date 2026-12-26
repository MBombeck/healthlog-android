package dev.healthlog.android.designsystem

import android.icu.number.NumberFormatter
import android.icu.number.Precision
import android.icu.text.DateFormat
import android.icu.text.DecimalFormat
import android.icu.text.ListFormatter
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.text.TimeZoneFormat
import android.icu.text.Transliterator
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.os.Build
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import java.text.ParsePosition
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** The app's formats: Android's own ICU, on the phone and under Robolectric alike. */
object IcuFormats : LocaleFormats {
    /** Traditional characters as simplified ones (`Hant-Hans`). The transliterator came with Android 10; before, the text stays as it is. */
    fun simplified(text: String): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Transliterator.getInstance("Hant-Hans").transliterate(text) else text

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
        language: Locale,
        grouping: Boolean = true,
        signed: Boolean = false,
    ): String {
        val locale = AppleRegions.numbers(language)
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

    /** `NumberFormatter` of Foundation reads strictly: "72.4" is no number in German. */
    override fun parseNumber(text: String, locale: Locale): Double? {
        val format = NumberFormat.getNumberInstance(AppleRegions.numbers(locale)) as DecimalFormat
        format.isParseStrict = true
        // ICU alone takes a space or an apostrophe between the digits of any language.
        val point = format.decimalFormatSymbols.decimalSeparator
        val parts = format.decimalFormatSymbols.groupingSeparator
        val isRead = { char: Char ->
            char.isLetterOrDigit() || char in "+-" || char == point || char == parts || (char == '\'' && parts == '\u2019') ||
                (Character.isSpaceChar(char) && Character.isSpaceChar(parts))
        }
        if (!text.all(isRead)) return null
        val position = ParsePosition(0)
        return format.parse(text, position)?.toDouble()?.takeIf { position.index == text.length }
    }

    override fun list(items: List<String>, locale: Locale): String = ListFormatter.getInstance(locale).format(items)

    /** Before Android 13 the system only has the list with "and", so the word of each language the app speaks stands here, as CLDR has it. */
    override fun orList(items: List<String>, locale: Locale): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return ListFormatter.getInstance(locale, ListFormatter.Type.OR, ListFormatter.Width.WIDE).format(items)
        if (items.size < 2) return items.joinToString()
        val (comma, or) = when (locale.language) {
            "de" -> ", " to " oder "
            "es" -> ", " to " o "
            "ko" -> ", " to " 또는 "
            "nl" -> ", " to " of "
            "ru" -> ", " to " или "
            "zh" -> "、" to "或"
            else -> ", " to if (items.size > 2) ", or " else " or "
        }
        return items.dropLast(1).joinToString(comma) + or + items.last()
    }

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(AppleRegions.percent(locale)).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String {
        if (skeleton == "jm") return time(instant, withSeconds = false, locale = locale, zone = zone)
        // "j" is the hour as the region counts it. Hours pinned to the locale are named here: not every ICU looks for them.
        val hour = when (locale.getUnicodeLocaleType("hc").orEmpty()) {
            "h12" -> 'h'
            "h23" -> 'H'
            else -> 'j'
        }
        if ('j' in skeleton && hour != 'j') return date(instant, skeleton.replace('j', hour), locale, zone)
        val local = instant.atZone(zone)
        val timed = skeleton.length > 2 && skeleton.takeLast(2) in setOf("jm", "hm", "Hm")
        if (timed) {
            val clock = AppleRegions.clockAfterDate(local.hour, local.minute, withYear = 'y' in skeleton, locale = locale)
            if (clock != null) return date(instant, skeleton.dropLast(2), locale, zone) + AppleRegions.joint(skeleton, locale) + clock
        }
        val format = DateFormat.getInstanceForSkeleton(skeleton, locale)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        val text = format.format(Date.from(instant))
        return when {
            timed -> AppleSpelling.time(text, hour = local.hour, locale = locale)
            // The short year without an apostrophe.
            locale.language == "en" && "yy" in skeleton && "yyyy" !in skeleton -> text.replace("\u2019", "")
            else -> text
        }
    }

    override fun time(instant: Instant, withSeconds: Boolean, locale: Locale, zone: ZoneId): String {
        val local = instant.atZone(zone)
        AppleRegions.clock(local.hour, local.minute, local.second.takeIf { withSeconds }, locale)?.let { return it }
        val format = DateFormat.getTimeInstance(if (withSeconds) DateFormat.MEDIUM else DateFormat.SHORT, locale)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        return AppleSpelling.time(format.format(Date.from(instant)), hour = local.hour, locale = locale)
    }

    override fun duration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String {
        if (unit == LocaleFormats.DurationUnit.hours || unit == LocaleFormats.DurationUnit.minutes) {
            AppleRegions.duration(amount, isHours = unit == LocaleFormats.DurationUnit.hours, locale)?.let { return it }
        }
        return measure(amount, unit, locale, MeasureFormat.FormatWidth.SHORT)
    }

    override fun genericZoneName(zone: ZoneId, locale: Locale): String? =
        TimeZoneFormat.getInstance(ULocale.forLocale(locale))
            .format(TimeZoneFormat.Style.GENERIC_LONG, TimeZone.getTimeZone(zone.id), HLClock.now().toEpochMilli())
            ?.ifEmpty { null }

    override fun wideDuration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String =
        measure(amount, unit, locale, MeasureFormat.FormatWidth.WIDE)

    private fun measure(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale, width: MeasureFormat.FormatWidth): String {
        val measure = when (unit) {
            LocaleFormats.DurationUnit.years -> MeasureUnit.YEAR
            LocaleFormats.DurationUnit.months -> MeasureUnit.MONTH
            LocaleFormats.DurationUnit.days -> MeasureUnit.DAY
            LocaleFormats.DurationUnit.hours -> MeasureUnit.HOUR
            LocaleFormats.DurationUnit.minutes -> MeasureUnit.MINUTE
            LocaleFormats.DurationUnit.seconds -> MeasureUnit.SECOND
        }
        return MeasureFormat.getInstance(locale, width).format(Measure(amount, measure))
    }
}

/**
 * Both systems format with ICU, but Apple ships a few words and signs of its
 * own. The app writes them as the iPhone does. What differs was measured, not
 * guessed. This is for what `AppleRegions` does not list: the languages the
 * interface has no texts in.
 */
private object AppleSpelling {
    /** Switzerland: 1'234 with the typewriter's sign. */
    fun number(text: String, locale: Locale): String = if (locale.country == "CH") text.replace('\u2019', '\'') else text

    fun time(text: String, hour: Int, locale: Locale): String {
        // One kind of gap in a time, the narrow one.
        val narrow = text.replace('\u00a0', '\u202f')
        return when (locale.language) {
            "es" -> {
                // Spanish never pads the hour, and Mexico writes "am" without dots.
                val unpadded = if (narrow.length > 1 && narrow[0] == '0' && narrow[1].isDigit()) narrow.drop(1) else narrow
                if (locale.country == "MX") unpadded.replace("a.m.", "am").replace("p.m.", "pm") else unpadded
            }
            "nl" -> narrow.replace(" a.m.", "\u202fAM").replace(" p.m.", "\u202fPM")
            // Six parts of the day instead of two.
            "zh" -> narrow.replace("上午", partOfDay(hour)).replace("下午", partOfDay(hour))
            else -> narrow
        }
    }

    private fun partOfDay(hour: Int): String = when (hour) {
        in 0..4 -> "凌晨"
        in 5..7 -> "早上"
        in 8..11 -> "上午"
        12 -> "中午"
        in 13..18 -> "下午"
        else -> "晚上"
    }
}
