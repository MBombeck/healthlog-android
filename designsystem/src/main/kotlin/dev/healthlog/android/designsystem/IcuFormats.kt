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
            return formatter.format(value).toString()
        }
        val text = NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
            it.isGroupingUsed = grouping
        }.format(value)
        return if (signed && value > 0 && text.any { it in '1'..'9' }) "+$text" else text
    }

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String =
        DateFormat.getInstanceForSkeleton(skeleton, locale).also {
            it.timeZone = TimeZone.getTimeZone(zone.id)
        }.format(Date.from(instant))

    override fun time(instant: Instant, withSeconds: Boolean, locale: Locale, zone: ZoneId): String =
        DateFormat.getTimeInstance(if (withSeconds) DateFormat.MEDIUM else DateFormat.SHORT, locale).also {
            it.timeZone = TimeZone.getTimeZone(zone.id)
        }.format(Date.from(instant))

    override fun duration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String =
        measure(amount, unit, locale, MeasureFormat.FormatWidth.SHORT)

    override fun wideDuration(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale): String =
        measure(amount, unit, locale, MeasureFormat.FormatWidth.WIDE)

    private fun measure(amount: Int, unit: LocaleFormats.DurationUnit, locale: Locale, width: MeasureFormat.FormatWidth): String {
        val measure = when (unit) {
            LocaleFormats.DurationUnit.hours -> MeasureUnit.HOUR
            LocaleFormats.DurationUnit.minutes -> MeasureUnit.MINUTE
            LocaleFormats.DurationUnit.seconds -> MeasureUnit.SECOND
        }
        return MeasureFormat.getInstance(locale, width).format(Measure(amount, measure))
    }
}
