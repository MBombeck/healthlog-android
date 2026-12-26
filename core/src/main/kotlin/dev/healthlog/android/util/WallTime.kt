package dev.healthlog.android.util

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * What somebody reads off a clock and types, as a moment. Agreed with the
 * server and the web. A time the spring leaves out moves on by the gap. One the
 * autumn has twice is the first; the second while that one runs, or "now" would
 * lie an hour back.
 */
object WallTime {
    /** [stored]: the moment that is being changed. Of a doubled time it keeps the one nearer to it. */
    fun instant(date: LocalDate, time: LocalTime, zone: ZoneId, stored: Instant? = null, now: Instant = HLClock.now()): Instant {
        val first = ZonedDateTime.of(date, time, zone)
        val second = first.withLaterOffsetAtOverlap()
        if (second.offset == first.offset) return first.toInstant()
        val takesSecond = if (stored != null) {
            Duration.between(stored, second.toInstant()).abs() < Duration.between(stored, first.toInstant()).abs()
        } else {
            // The clocks go back at the end of the first round, which is where the second begins.
            val turn = zone.rules.getTransition(first.toLocalDateTime())
            val length = turn.duration.abs()
            now >= turn.instant && now < turn.instant + length
        }
        return (if (takesSecond) second else first).toInstant()
    }
}
