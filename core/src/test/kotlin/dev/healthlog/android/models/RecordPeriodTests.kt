package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Which periods of the records page a day falls into, each asked on its own. */
class RecordPeriodTests {
    private val calendar = Calendar(ZoneId.of("Europe/Berlin"))

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).atTime(LocalTime.NOON).atZone(calendar.timeZone).toInstant()

    private fun buckets(achievedAt: java.time.Instant, now: java.time.Instant, firstWeekday: Int = 2) =
        TimeBucket.buckets(achievedAt = achievedAt, now = now, calendar = calendar, firstWeekday = firstWeekday)

    @Test
    fun `across new year the week goes on, month and year do not`() {
        val weekOnly = setOf(TimeBucket.week, TimeBucket.allTime)
        for (firstWeekday in listOf(1, 2)) {
            fun periods(day: Int) = buckets(day(2026, 12, 29), day(2027, 1, day), firstWeekday)
            assertEquals(weekOnly, periods(1))
            assertEquals(weekOnly, periods(2))
            // Sunday the third starts a new week only where weeks start on Sunday.
            assertEquals(if (firstWeekday == 1) setOf(TimeBucket.allTime) else weekOnly, periods(3))
            assertEquals(setOf(TimeBucket.allTime), periods(4))
        }
    }

    @Test
    fun `a month that turns in the middle of a week keeps week and year`() {
        val periods = buckets(day(2026, 9, 29), day(2026, 10, 1))
        assertEquals(setOf(TimeBucket.week, TimeBucket.year, TimeBucket.allTime), periods)
        assertEquals(TimeBucket.week, TimeBucket.narrowest(of = periods))
    }

    @Test
    fun `today is in every period, four years ago only in all time`() {
        val today = day(2026, 9, 16)
        assertEquals(TimeBucket.entries.toSet(), buckets(today, today))
        assertEquals(setOf(TimeBucket.allTime), buckets(day(2022, 9, 16), today))
        assertEquals(TimeBucket.allTime, TimeBucket.narrowest(of = emptySet()))
    }
}
