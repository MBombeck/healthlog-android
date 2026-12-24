package dev.healthlog.android.screens.insights

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId

/** The steps from day to day under a curve, out of `IntradayPulseMath.swift`. A key names a day, so no zone and no clock change can move it. */
object IntradayDays {
    fun dayKey(`in`: ZoneId, now: Instant = HLClock.now()): String = ProfileDay.key(now, timeZone = `in`)

    /** Null for something that is no day. */
    fun shift(dayKey: String, by: Int): String? = if (ProfileDay.anchor(forKey = dayKey) == null) null else ProfileDay.key(dayKey, addingDays = by)

    /** Null on today: there is no tomorrow. */
    fun nextDayKey(after: String, todayKey: String): String? = shift(after, by = 1)?.takeIf { it <= todayKey }
}
