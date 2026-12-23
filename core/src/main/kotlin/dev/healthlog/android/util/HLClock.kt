package dev.healthlog.android.util

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The one place that reads the clock and the device's time zone.
 *
 * iOS reads `.now` directly in hundreds of places. Here each of them is
 * `HLClock.now()`, so a capture or a test can replay a fixed moment.
 * port/forbidden.py rejects every other way to ask for the time.
 */
object HLClock {
    @Volatile
    private var fixed: Clock? = null

    fun now(): Instant = (fixed ?: Clock.systemUTC()).instant()

    /** The device's zone. Rules about the account's day take the profile's zone as a parameter. */
    fun zone(): ZoneId = fixed?.zone ?: ZoneId.systemDefault()

    /** Holds the clock at [instant] until [release]. Tests and captures only. */
    fun hold(instant: Instant, zone: ZoneId) {
        fixed = Clock.fixed(instant, zone)
    }

    fun release() {
        fixed = null
    }
}
