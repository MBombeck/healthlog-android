package dev.healthlog.android.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields

/**
 * The part of Foundation's gregorian `Calendar` the transferred code uses, so
 * its lines keep their shape. Everything here is about days on the clock of
 * [timeZone]; seconds are added with `Instant.plusSeconds`. Before 1582
 * Foundation counts in the Julian calendar and this does not; no date of the
 * app lies there.
 */
data class Calendar(val timeZone: ZoneId) {
    /** The first moment of the day. Where the clocks skip midnight that is one o'clock. */
    fun startOfDay(date: Instant): Instant = day(date).atStartOfDay(timeZone).toInstant()

    /** `date(byAdding: .day, value:to:)` */
    fun dateByAddingDays(value: Int, to: Instant): Instant = to.atZone(timeZone).plusDays(value.toLong()).toInstant()

    /** 1 is Sunday, 7 is Saturday, as in `component(.weekday, from:)`. */
    fun weekday(date: Instant): Int = day(date).dayOfWeek.value % 7 + 1

    fun hour(date: Instant): Int = date.atZone(timeZone).hour

    fun minute(date: Instant): Int = date.atZone(timeZone).minute

    /** `dateComponents([.year, .month, .day], from:)` */
    fun day(date: Instant): LocalDate = date.atZone(timeZone).toLocalDate()

    /** `dateComponents([.day], from:to:)`: whole days on the clock, whatever their length. */
    fun days(from: Instant, to: Instant): Int = ChronoUnit.DAYS.between(from.atZone(timeZone), to.atZone(timeZone)).toInt()

    fun isDate(date: Instant, inSameDayAs: Instant): Boolean = day(date) == day(inSameDayAs)

    /**
     * The moment the clock shows this time on the day of [of], everywhere in the
     * app and on the server: a time that comes twice is the first of the two, a
     * time the clocks skip moves on by the gap, so 02:30 in Berlin in March is
     * 03:30. Foundation's `date(bySettingHour:minute:second:of:)` says 03:00.
     */
    fun dateBySettingTime(hour: Int, minute: Int, of: Instant): Instant =
        day(of).atTime(LocalTime.of(hour, minute)).atZone(timeZone).toInstant()

    /** `date(from:)` for a day alone: its first moment. Components beyond their range count on. */
    fun date(year: Int, month: Int, day: Int): Instant = lenientDay(year, month, day).atStartOfDay(timeZone).toInstant()

    /** `component(.weekOfYear)` of the ISO 8601 calendar. */
    fun isoWeekOfYear(date: Instant): Int = day(date).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    companion object {
        val utc = Calendar(ZoneOffset.UTC)

        /** `Calendar.current` */
        val current: Calendar
            get() = Calendar(HLClock.zone())

        fun lenientDay(year: Int, month: Int, day: Int): LocalDate =
            LocalDate.of(year, 1, 1).plusMonths(month - 1L).plusDays(day - 1L)
    }
}

/** `timeIntervalSince(_:)`, in seconds. */
fun Instant.timeIntervalSince(other: Instant): Double =
    (epochSecond - other.epochSecond) + (nano - other.nano) / 1e9

/** `addingTimeInterval(_:)`. A second is exact, a fraction as fine as a millisecond needs. */
fun Instant.addingTimeInterval(seconds: Double): Instant {
    val whole = kotlin.math.floor(seconds)
    return plusSeconds(whole.toLong()).plusNanos(((seconds - whole) * 1e9).rounded().toLong())
}
