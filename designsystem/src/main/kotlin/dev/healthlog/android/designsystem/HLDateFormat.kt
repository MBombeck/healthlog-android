package dev.healthlog.android.designsystem

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The order of day, month and year, as the account says. Every date in the app is written here. */
enum class HLDateFormat(override val rawValue: String) : RawRepresentable {
    /** As the language has it. */
    auto("AUTO"),
    dayMonthYear("DMY"),
    monthDayYear("MDY"),
    yearMonthDay("YMD"),
    ;

    enum class Style(internal val skeleton: String) {
        /** 30.11.2026 */
        numeric("yMd"),

        /** 30. Nov. 2026 */
        abbreviated("yMMMd"),
        long("yMMMMd"),

        /** With the day of the week. */
        complete("yMMMMEEEEd"),
    }

    val label: String
        get() = when (this) {
            auto -> localized("settings.date_format.auto")
            dayMonthYear -> localized("settings.date_format.dmy")
            monthDayYear -> localized("settings.date_format.mdy")
            yearMonthDay -> localized("settings.date_format.ymd")
        }

    /** A locale that writes the date in this order. */
    val formattingLocale: Locale
        get() = when (this) {
            auto -> Locale.getDefault()
            dayMonthYear -> AppLanguage.current.dayMonthYearLocale
            monthDayYear -> Locale.US
            yearMonthDay -> Locale.CANADA
        }

    fun formatDate(date: Instant, style: Style = Style.abbreviated, timeZone: ZoneId = HLClock.zone()): String =
        LocaleFormats.current.date(date, style.skeleton, locale(style), timeZone)

    /** Korean has no locale of its own for the other orders: a month in words stays Korean, only the numbers turn. */
    internal fun locale(style: Style): Locale =
        if (this == auto || style == Style.numeric || AppLanguage.current != AppLanguage.ko) formattingLocale else AppLanguage.current.formattingLocale

    fun formatDateTime(date: Instant, style: Style = Style.abbreviated, timeFormat: HLTimeFormat = HLTimeFormat.auto): String =
        LocaleFormats.current.date(date, style.skeleton + timeFormat.skeleton, dateTimeLocale(locale(style), timeFormat), HLClock.zone())

    companion object {
        const val defaultsKey = "hl.settings.dateFormat"

        /** What the server said last. */
        fun current(defaults: UserDefaults): HLDateFormat = entries.fromRawValue(defaults.string(forKey = defaultsKey)) ?: auto

        /**
         * The formats of the account, for the texts that are built without its
         * settings at hand. iOS reads `UserDefaults.standard`; the app sets
         * this from the same two keys.
         */
        @Volatile
        var defaults: UserDefaults? = null

        private fun dateTimeLocale(dateOrder: Locale, timeFormat: HLTimeFormat): Locale = when (timeFormat) {
            HLTimeFormat.auto -> dateOrder
            HLTimeFormat.twelveHour -> Locale.Builder().setLocale(dateOrder).setUnicodeLocaleKeyword("hc", "h12").build()
            HLTimeFormat.twentyFourHour -> Locale.Builder().setLocale(dateOrder).setUnicodeLocaleKeyword("hc", "h23").build()
        }

        private val HLTimeFormat.skeleton: String get() = when (this) {
            HLTimeFormat.auto -> "jm"
            HLTimeFormat.twelveHour -> "hm"
            HLTimeFormat.twentyFourHour -> "Hm"
        }

        fun date(date: Instant, style: Style = Style.abbreviated): String = (defaults?.let(::current) ?: auto).formatDate(date, style)

        fun dateTime(date: Instant, style: Style = Style.abbreviated): String {
            val defaults = defaults ?: return auto.formatDateTime(date, style)
            return current(defaults).formatDateTime(date, style, HLTimeFormat.current(defaults))
        }

        /** The clock in the account's format. */
        internal fun time(date: Instant): String = defaults?.let { HLTimeFormat.time(date, it) } ?: HLTimeFormat.auto.formatTime(date)

        /** "30 Nov", with the year only when it is another one. */
        fun dayMonth(date: Instant, relativeTo: Instant = HLClock.now(), locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
            appendingYearIfNeeded(date, "MMMd", relativeTo, locale, calendar)

        /** The shortest day: German writes the month as a number. */
        internal fun shortDayMonth(date: Instant, language: AppLanguage = AppLanguage.current, calendar: Calendar = Calendar.current): String =
            LocaleFormats.current.date(date, language.shortDayMonthTemplate, language.formattingLocale, calendar.timeZone)

        /** [base] is a skeleton without a year. */
        fun appendingYearIfNeeded(
            date: Instant,
            base: String,
            relativeTo: Instant = HLClock.now(),
            locale: Locale = Locale.getDefault(),
            calendar: Calendar = Calendar.current,
        ): String {
            val sameYear = calendar.day(date).year == calendar.day(relativeTo).year
            return LocaleFormats.current.date(date, if (sameYear) base else "y$base", locale, calendar.timeZone)
        }
    }
}
