package dev.healthlog.android.designsystem

import android.icu.text.DateFormat
import android.icu.text.NumberFormat
import android.icu.util.TimeZone
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** The app's formats: Android's own ICU, on the phone and under Robolectric alike. */
object IcuFormats : LocaleFormats {
    override fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
        }.format(value)

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String =
        DateFormat.getInstanceForSkeleton(skeleton, locale).also {
            it.timeZone = TimeZone.getTimeZone(zone.id)
        }.format(Date.from(instant))
}
