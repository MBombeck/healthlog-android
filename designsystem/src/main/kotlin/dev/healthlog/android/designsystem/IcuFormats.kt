package dev.healthlog.android.designsystem

import android.icu.number.NumberFormatter
import android.icu.number.Precision
import android.icu.text.DateFormat
import android.icu.text.NumberFormat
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
    override fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return NumberFormatter.withLocale(locale)
                .precision(Precision.minMaxFraction(minimumFractionDigits, maximumFractionDigits))
                .format(value).toString()
        }
        return NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
        }.format(value)
    }

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String =
        DateFormat.getInstanceForSkeleton(skeleton, locale).also {
            it.timeZone = TimeZone.getTimeZone(zone.id)
        }.format(Date.from(instant))
}
