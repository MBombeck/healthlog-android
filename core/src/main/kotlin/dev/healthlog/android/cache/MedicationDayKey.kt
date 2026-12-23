package dev.healthlog.android.cache

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId

/**
 * The day in the cache key of today's doses, in the account's zone like the
 * doses themselves. Yesterday's list then has another key and cannot be shown
 * as "taken today".
 */
object MedicationDayKey {
    fun string(`for`: Instant = HLClock.now(), timeZone: ZoneId): String = ProfileDay.key(`for`, timeZone)
}
// omitted: formatter: ProfileDay writes the same four, two and two digits
