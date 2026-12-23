package dev.healthlog.android.cache

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId

/**
 * The day in the cache key of texts the server writes once a day. It is the
 * account's day; the name is older than that.
 */
object BerlinDayKey {
    fun string(`for`: Instant = HLClock.now(), timeZone: ZoneId): String = ProfileDay.key(`for`, timeZone)

    /** Seconds to the next midnight, 24 hours at most: the night the clocks go back has 25. */
    fun secondsUntilNextMidnight(from: Instant = HLClock.now(), timeZone: ZoneId): Double {
        val calendar = Calendar(timeZone)
        val nextMidnight = calendar.startOfDay(calendar.dateByAddingDays(1, to = calendar.startOfDay(from)))
        return nextMidnight.timeIntervalSince(from).coerceIn(0.0, 24.0 * 60 * 60)
    }
}
// omitted: accountTimeZone, calendar: the caller names the zone, its box belongs to data
