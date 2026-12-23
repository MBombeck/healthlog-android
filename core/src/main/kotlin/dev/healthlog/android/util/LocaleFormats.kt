package dev.healthlog.android.util

import java.text.NumberFormat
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

    /** 0.01 as a percentage: shows where the language puts the sign. */
    fun onePercent(locale: Locale): String

    /** [skeleton] names the fields, as in `setLocalizedDateFormatFromTemplate`: "dMMM", "jm". The language orders them. */
    fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String

    companion object {
        @Volatile
        var current: LocaleFormats = JdkFormats
    }
}

/** Good enough for tests in which a format is not the subject. */
private object JdkFormats : LocaleFormats {
    override fun number(value: Double, minimumFractionDigits: Int, maximumFractionDigits: Int, locale: Locale): String =
        NumberFormat.getNumberInstance(locale).also {
            it.minimumFractionDigits = minimumFractionDigits
            it.maximumFractionDigits = maximumFractionDigits
        }.format(value)

    override fun onePercent(locale: Locale): String = NumberFormat.getPercentInstance(locale).format(0.01)

    override fun date(instant: Instant, skeleton: String, locale: Locale, zone: ZoneId): String =
        error("Dates need ICU. Install IcuFormats, or run this test with Robolectric.")
}
