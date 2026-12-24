package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.Locale

/**
 * The days of the timeline as whole numbers, counted from 1970. The server
 * names a day by its key in the zone of the record; a number can be placed,
 * compared and zoomed without a clock or a zone coming in between.
 */
object TimelineDay {
    private val keyPattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    /** Null for anything that is no day. */
    fun number(key: String): Int? {
        if (!keyPattern.matches(key)) return null
        val (year, month, day) = key.split('-').map { it.toInt() }
        if (month !in 1..12 || day !in 1..daysIn(year = year, month = month)) return null
        return number(year = year, month = month, day = day)
    }

    fun number(year: Int, month: Int, day: Int): Int = LocalDate.of(year, month, day).toEpochDay().toInt()

    data class Parts(val year: Int, val month: Int, val day: Int)

    fun components(number: Int): Parts =
        LocalDate.ofEpochDay(number.toLong()).let { Parts(year = it.year, month = it.monthValue, day = it.dayOfMonth) }

    fun key(number: Int): String {
        val parts = components(number)
        return String.format(Locale.ROOT, "%04d-%02d-%02d", parts.year, parts.month, parts.day)
    }

    fun daysIn(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

    /** 0 is Monday, 6 is Sunday. */
    fun weekday(number: Int): Int = Math.floorMod(number + 3, 7)

    /** The first day of the stretch [day] falls into. */
    fun bucketStart(day: Int, bucket: TimelineBucket): Int = when (bucket) {
        TimelineBucket.day -> day
        TimelineBucket.week -> day - weekday(day)
        TimelineBucket.month -> components(day).let { number(year = it.year, month = it.month, day = 1) }
        TimelineBucket.quarter -> components(day).let { number(year = it.year, month = it.month - (it.month - 1) % 3, day = 1) }
    }

    /** The first day of the stretch after the one that begins at [start]. */
    fun bucketAfter(start: Int, bucket: TimelineBucket): Int = when (bucket) {
        TimelineBucket.day -> start + 1
        TimelineBucket.week -> start + 7
        TimelineBucket.month, TimelineBucket.quarter -> {
            val parts = components(start)
            val month = parts.month + if (bucket == TimelineBucket.month) 1 else 3
            if (month > 12) number(year = parts.year + 1, month = month - 12, day = 1) else number(year = parts.year, month = month, day = 1)
        }
    }

    /** Counts the stretches: two neighbours differ by one. */
    fun bucketIndex(day: Int, bucket: TimelineBucket): Int = when (bucket) {
        TimelineBucket.day -> day
        TimelineBucket.week -> Math.floorDiv(bucketStart(day, TimelineBucket.week), 7)
        TimelineBucket.month -> components(day).let { it.year * 12 + it.month - 1 }
        TimelineBucket.quarter -> components(day).let { it.year * 4 + (it.month - 1) / 3 }
    }

    fun monthStart(day: Int): Int = bucketStart(day, TimelineBucket.month)

    /** The day of a moment. The server cuts the days of the timeline in the zone of the account. */
    fun key(of: Instant, calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): String = ProfileDay.key(of, timeZone = calendar.timeZone)

    /** Midday, to write the day as text. */
    fun date(number: Int, calendar: Calendar = Calendar.current): Instant =
        LocalDate.ofEpochDay(number.toLong()).atTime(LocalTime.NOON).atZone(calendar.timeZone).toInstant()
}
