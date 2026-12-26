package dev.healthlog.android.designsystem

import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.countingHours
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** 12 or 24 hours, as the account says. Every clock in the app is written here. */
enum class HLTimeFormat(override val rawValue: String) : RawRepresentable {
    /** As the language has it. */
    auto("AUTO"),
    twelveHour("H12"),
    twentyFourHour("H24"),
    ;

    val label: String
        get() = when (this) {
            auto -> localized("settings.time_format.auto")
            twelveHour -> localized("settings.time_format.h12")
            twentyFourHour -> localized("settings.time_format.h24")
        }

    /** The device's language, and only the hours pinned by the account. */
    val formattingLocale: Locale
        get() = when (this) {
            auto -> DeviceLocale.current
            twelveHour -> localeForcing("h12")
            twentyFourHour -> localeForcing("h23")
        }

    fun formatTime(date: Instant, zone: ZoneId = HLClock.zone()): String = shortTime(date, locale = formattingLocale, timeZone = zone)

    companion object {
        const val defaultsKey = "hl.settings.timeFormat"

        /** What the server said last. */
        fun current(defaults: UserDefaults): HLTimeFormat = entries.fromRawValue(defaults.string(forKey = defaultsKey)) ?: auto

        private fun localeForcing(cycle: String): Locale = Locale.getDefault().countingHours(cycle)

        /** 08:00, 8:00 AM: the form of the status bar. */
        fun shortTime(date: Instant, locale: Locale, timeZone: ZoneId): String =
            LocaleFormats.current.time(date, withSeconds = false, locale = locale, zone = timeZone)

        /** 08:00:05, for two events in one minute. */
        fun timeWithSeconds(date: Instant, locale: Locale, timeZone: ZoneId): String =
            LocaleFormats.current.time(date, withSeconds = true, locale = locale, zone = timeZone)

        fun timeWithSeconds(date: Instant, defaults: UserDefaults): String =
            timeWithSeconds(date, locale = current(defaults).formattingLocale, timeZone = HLClock.zone())

        fun time(date: Instant, defaults: UserDefaults, zone: ZoneId = HLClock.zone()): String = current(defaults).formatTime(date, zone)

        /** Seconds as "1 Std. 20 Min.", rounded to the minute. A full hour has no minutes, less than a minute is none. */
        fun duration(interval: Double, locale: Locale = Locale.getDefault()): String =
            durationParts(interval, locale = locale).joinToString(" ")

        /** Hours and minutes for themselves, for a cell with two lines. */
        fun durationParts(interval: Double, locale: Locale = Locale.getDefault()): List<String> {
            val totalMinutes = (maxOf(0.0, interval) / 60).rounded().toInt()
            val hours = totalMinutes / 60
            val minutes = totalMinutes % 60
            // Each on its own: together, German puts a comma between them.
            val parts = mutableListOf<String>()
            if (hours > 0) parts += LocaleFormats.current.duration(hours, LocaleFormats.DurationUnit.hours, locale)
            if (minutes > 0 || hours == 0) parts += LocaleFormats.current.duration(minutes, LocaleFormats.DurationUnit.minutes, locale)
            return parts
        }

        /** A time that belongs to no date. Beyond a day it starts over. */
        fun clock(minutesAfterMidnight: Int, locale: Locale): String {
            val minutesPerDay = 24 * 60
            val wrapped = ((minutesAfterMidnight % minutesPerDay) + minutesPerDay) % minutesPerDay
            // Counted from a day in GMT, so no change of the clocks can move it.
            return shortTime(Instant.ofEpochSecond(wrapped * 60L), locale = locale, timeZone = ZoneOffset.UTC)
        }

        fun clock(minutesAfterMidnight: Int, defaults: UserDefaults): String =
            clock(minutesAfterMidnight, locale = current(defaults).formattingLocale)
    }
}
// omitted: clockText, formatters: IcuFormats makes the formatter
