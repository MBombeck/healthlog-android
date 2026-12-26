package dev.healthlog.android.screens.labs

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601WithFractional
import java.time.Instant
import java.time.ZoneId

/**
 * The dates of a wire that sends them as text. A text it cannot read is shown
 * as it is.
 *
 * A scanned lab report states a date only; the server stores it at noon UTC,
 * older rows at midnight UTC. Such a moment names a calendar date and is never
 * moved into the zone of the device. [labDate], [labDateTime] and [readingDate]
 * apply that rule; [parse], [mediumDate] and [mediumDateTime] stay the raw
 * moment, for the metrics a person defines.
 */
object LabsDateFormat {
    fun parse(raw: String): Instant? = iso8601WithFractional(raw)

    /** Exactly midnight or noon UTC: a date and not the moment of a draw. */
    fun isDateOnly(date: Instant): Boolean = CalendarDate.isAnchor(date)

    fun isDateOnly(raw: String): Boolean = parse(raw)?.let(::isDateOnly) ?: false

    /** Where the labs place a reading: one with a date only at noon of that date here, else its moment. */
    fun readingDate(raw: String, calendar: Calendar = Calendar.current): Instant? = parse(raw)?.let { readingDate(it, calendar) }

    fun readingDate(instant: Instant, calendar: Calendar = Calendar.current): Instant =
        if (isDateOnly(instant)) CalendarDate.localDay(ofStored = instant, calendar = calendar) else instant

    fun mediumDate(raw: String, timeZone: ZoneId = HLClock.zone()): String = parse(raw)?.let { HLDateFormat.date(it, timeZone = timeZone) } ?: raw

    fun mediumDateTime(raw: String, timeZone: ZoneId = HLClock.zone()): String = parse(raw)?.let { HLDateFormat.dateTime(it, timeZone = timeZone) } ?: raw

    fun labDate(raw: String): String = readingDate(raw)?.let { HLDateFormat.date(it) } ?: raw

    /** One with a date only has no time of day, so it shows its date alone. */
    fun labDateTime(raw: String): String {
        val instant = parse(raw) ?: return raw
        return if (isDateOnly(instant)) labDate(raw) else HLDateFormat.dateTime(instant)
    }
}

// inlined: dayMilliseconds, noonMilliseconds: CalendarDate.isAnchor
