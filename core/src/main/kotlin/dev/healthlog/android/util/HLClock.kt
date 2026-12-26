package dev.healthlog.android.util

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The one place that reads the clock and the time zones.
 *
 * iOS reads `.now` directly in hundreds of places. Here each of them is
 * `HLClock.now()`, so a capture or a test can replay a fixed moment.
 * port/forbidden.py rejects every other way to ask for the time.
 */
object HLClock {
    @Volatile
    private var fixed: Clock? = null

    fun now(): Instant = (fixed ?: Clock.systemUTC()).instant()

    /**
     * The zone the app asks and shows in: the one of the profile, wherever the
     * phone is. Agreed with the server, the web and iOS after 1.8.0. Before the
     * profile is known it is the one of the phone.
     */
    fun zone(): ZoneId = ProfileTimeZoneBox.shared.current

    /** The zone of the phone: when a reminder rings, and the question whether the account should follow. Nothing that was recorded. */
    fun deviceZone(): ZoneId = fixed?.zone ?: ZoneId.systemDefault()

    /** Holds the clock at [instant] until [release]. Tests and captures only. */
    fun hold(instant: Instant, zone: ZoneId) {
        fixed = Clock.fixed(instant, zone)
    }

    fun release() {
        fixed = null
    }
}
