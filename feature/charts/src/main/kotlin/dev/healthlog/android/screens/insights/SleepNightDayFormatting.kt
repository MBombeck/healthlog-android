package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId

/** The date of a night. The server stamps it as a day, so no time zone moves it. */
object SleepNightDay {
    fun localAnchor(forDayKey: String, timeZone: ZoneId = HLClock.zone()): Instant? = ProfileDay.startOfDay(forKey = forDayKey, timeZone = timeZone)

    fun dayKey(`for`: SleepSession): String = SleepNightRepository.utcDayKey(`for` = `for`.night)

    fun label(forDayKey: String, timeZone: ZoneId = HLClock.zone()): String? = localAnchor(forDayKey, timeZone)?.let { HLDateFormat.date(it, timeZone = timeZone) }
    // inlined: displayDate, labelStyle: label
}

/** Minutes of sleep in words. */
object SleepDurationFormat {
    /** "7 h 12 min" or "45 min"; a dash for none. */
    fun hoursMinutes(minutes: Int?): String {
        if (minutes == null || minutes <= 0) return HLValueFormat.placeholder
        val hours = minutes / 60
        val mins = minutes % 60
        return if (hours > 0) localized("sleep.duration.hm %lld %lld", hours, mins) else localized("sleep.duration.m %lld", mins)
    }

    /** A time of day in the form of the account. Minutes past midnight wrap. */
    fun clockTime(minutesOfDay: Int, defaults: UserDefaults = UserDefaults.standard): String =
        HLTimeFormat.clock(minutesAfterMidnight = minutesOfDay.mod(1440), defaults = defaults)
}
