package dev.healthlog.android.designsystem

import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.countingHours
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The order of day, month and year, as the account says. Every date in the app is written here. */
enum class HLDateFormat(override val rawValue: String) : RawRepresentable {
    /** As the language has it. */
    auto("AUTO"),
    /** With dots. */
    dayMonthYear("DMY"),
    dayMonthYearSlashes("DMY_SLASH"),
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
            dayMonthYearSlashes -> localized("settings.date_format.dmy_slash")
            monthDayYear -> localized("settings.date_format.mdy")
            yearMonthDay -> localized("settings.date_format.ymd")
        }

    /** The locale that writes a date in the order of this choice, the same one the web app takes for numbers. */
    private val orderLocale: Locale
        get() = when (this) {
            auto -> DeviceLocale.current
            dayMonthYear -> Locale.GERMANY
            dayMonthYearSlashes -> Locale.UK
            monthDayYear -> Locale.US
            yearMonthDay -> Locale.CANADA
        }

    fun formatDate(date: Instant, style: Style = Style.abbreviated, timeZone: ZoneId = HLClock.zone()): String =
        LocaleFormats.current.date(date, style.skeleton, locale(style), timeZone)

    /** The choice turns the numbers. Words are always those of the app's language, and of all languages only English writes them in more than one order. */
    internal fun locale(style: Style): Locale = when {
        this == auto || style == Style.numeric -> orderLocale
        AppLanguage.current != AppLanguage.en -> AppLanguage.current.formattingLocale
        this == dayMonthYear -> dayMonthYearSlashes.orderLocale
        else -> orderLocale
    }

    fun formatDateTime(date: Instant, style: Style = Style.abbreviated, timeFormat: HLTimeFormat = HLTimeFormat.auto, timeZone: ZoneId = HLClock.zone()): String =
        LocaleFormats.current.date(date, style.skeleton + timeFormat.skeleton, dateTimeLocale(locale(style), timeFormat), timeZone)

    /**
     * The day and the time of [date] with the fields of [skeleton] spelled out,
     * both in the form the person chose; the year too when it is another one.
     * Swift hands out the locale (`spelledDateTimeLocale`), here the language
     * needs the fields as well.
     */
    fun spelledDateTime(date: Instant, skeleton: String, hasTime: Boolean, now: Instant, calendar: Calendar, defaults: UserDefaults): String {
        val clock = HLTimeFormat.current(defaults)
        return appendingYearIfNeeded(date, if (hasTime) skeleton + clock.skeleton else skeleton, now, dateTimeLocale(locale(Style.complete), clock), calendar)
    }

    companion object {
        const val defaultsKey = "hl.settings.dateFormat"

        /** What the server said last. */
        fun current(defaults: UserDefaults = UserDefaults.standard): HLDateFormat = entries.fromRawValue(defaults.string(forKey = defaultsKey)) ?: auto

        /** What the settings offer: the slashes from a server that takes them, or while they are the choice. */
        fun choices(chosen: HLDateFormat, featureKeys: String? = ServerFeatureKeys.storedValue()): List<HLDateFormat> =
            entries.filter { it != dayMonthYearSlashes || it == chosen || ServerFeatureKeys.isOpen(ServerFeatureKey.dateFormatSlashes, stored = featureKeys) }

        private fun dateTimeLocale(dateOrder: Locale, timeFormat: HLTimeFormat): Locale = when (timeFormat) {
            HLTimeFormat.auto -> dateOrder
            HLTimeFormat.twelveHour -> dateOrder.countingHours("h12")
            HLTimeFormat.twentyFourHour -> dateOrder.countingHours("h23")
        }

        private val HLTimeFormat.skeleton: String get() = when (this) {
            HLTimeFormat.auto -> "jm"
            HLTimeFormat.twelveHour -> "hm"
            HLTimeFormat.twentyFourHour -> "Hm"
        }

        /** [timeZone] is the account's where the moment of a reading is shown, see [ProfileDay][dev.healthlog.android.util.ProfileDay]. */
        fun date(date: Instant, style: Style = Style.abbreviated, timeZone: ZoneId = HLClock.zone()): String = current().formatDate(date, style, timeZone)

        fun dateTime(date: Instant, style: Style = Style.abbreviated, timeZone: ZoneId = HLClock.zone()): String =
            current().formatDateTime(date, style, HLTimeFormat.current(UserDefaults.standard), timeZone)

        /** The clock in the account's format. */
        internal fun time(date: Instant): String = HLTimeFormat.time(date, UserDefaults.standard)

        /** "30 Nov", with the year only when it is another one. */
        fun dayMonth(date: Instant, relativeTo: Instant = HLClock.now(), locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
            appendingYearIfNeeded(date, "MMMd", relativeTo, locale, calendar)

        /** The shortest day: German writes the month as a number. */
        fun shortDayMonth(date: Instant, language: AppLanguage = AppLanguage.current, calendar: Calendar = Calendar.current): String =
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

// inlined: spelledDateTimeLocale: spelledDateTime
