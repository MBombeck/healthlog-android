package dev.healthlog.android.app

import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.repositories.AuthMeServerPrefs
import dev.healthlog.android.screens.medications.CadenceWeekdayChips
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.SeriesDownsampler
import dev.healthlog.android.util.bucketFirstDay
import dev.healthlog.android.util.hlJson
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The first day of the week, from server 1.51 on. The page of the cycle comes with its package. */
class WeekStartTests {
    private val defaults = InMemoryUserDefaults()

    @Test
    fun `without the fields every week stays as it was`() {
        HLWeekStart.record(weekStart = null, weekStartDay = null, defaults = defaults)
        assertNull(HLWeekStart.stored(defaults = defaults))
        assertNull(HLWeekStart.bucketFirstWeekday(defaults = defaults))
        assertNull(HLWeekStart.displayFirstWeekday(stored = null, device = 1))
        assertEquals(WeekFields.of(Locale.getDefault()).firstDayOfWeek, HLWeekStart.bucketFirstDay(defaults = defaults))
    }

    @Test
    fun `a server that stops sending the fields gives the old behaviour back`() {
        HLWeekStart.record(weekStart = "SUNDAY", weekStartDay = 7, defaults = defaults)
        assertEquals(HLWeekStart.sunday, HLWeekStart.stored(defaults = defaults))
        HLWeekStart.record(weekStart = null, weekStartDay = null, defaults = defaults)
        assertNull(HLWeekStart.stored(defaults = defaults))
        assertNull(HLWeekStart.bucketFirstWeekday(defaults = defaults))
    }

    @Test
    fun `charts cut their weeks where the server does`() {
        for ((choice, day, first) in listOf(Triple("AUTO", 1, DayOfWeek.MONDAY), Triple("SUNDAY", 7, DayOfWeek.SUNDAY), Triple("SATURDAY", 6, DayOfWeek.SATURDAY))) {
            HLWeekStart.record(weekStart = choice, weekStartDay = day, defaults = defaults)
            assertEquals(choice, first, HLWeekStart.bucketFirstDay(defaults = defaults))
        }
    }

    @Test
    fun `the means of a week follow the day they are given`() {
        val points = listOf(
            SeriesPoint(id = "sat", at = Instant.parse("2026-12-05T10:00:00Z"), value = 10.0),
            SeriesPoint(id = "sun", at = Instant.parse("2026-12-06T10:00:00Z"), value = 20.0),
        )
        fun weeks(firstDay: DayOfWeek) = SeriesDownsampler.aggregate(points, by = SeriesDownsampler.Bucket.week, calendar = Calendar(ZoneId.of("Europe/Berlin")), firstDay = firstDay).size
        assertEquals(2, weeks(DayOfWeek.SUNDAY))
        assertEquals(1, weeks(DayOfWeek.MONDAY))
    }

    @Test
    fun `calendars start on the pinned day, else on the one of the device`() {
        assertEquals(2, HLWeekStart.displayFirstWeekday(stored = HLWeekStart.monday, device = 1))
        assertEquals(1, HLWeekStart.displayFirstWeekday(stored = HLWeekStart.sunday, device = 2))
        assertEquals(7, HLWeekStart.displayFirstWeekday(stored = HLWeekStart.saturday, device = 2))
        assertEquals(1, HLWeekStart.displayFirstWeekday(stored = HLWeekStart.auto, device = 1))
        assertEquals(2, HLWeekStart.displayFirstWeekday(stored = HLWeekStart.auto, device = 2))
    }

    @Test
    fun `rows of weekdays turn and count from the first day`() {
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 1), HLWeekStart.weekdayOrder(first = 2))
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), HLWeekStart.weekdayOrder(first = 7))
        assertEquals(0, HLWeekStart.rowIndex(of = 2, first = 2))
        assertEquals(6, HLWeekStart.rowIndex(of = 1, first = 2))
        assertEquals(1, HLWeekStart.rowIndex(of = 1, first = 7))
        val symbols = listOf("S", "M", "T", "W", "T2", "F", "Sa")
        assertEquals(listOf("M", "T", "W", "T2", "F", "Sa", "S"), HLWeekStart.rotated(symbols, first = 2))
        assertEquals(symbols, HLWeekStart.rotated(symbols, first = 1))
    }

    @Test
    fun `the days of ISO on those of a calendar`() {
        assertEquals(listOf(2, 7, 1, null), listOf(1, 6, 7, 0).map { HLWeekStart.calendarWeekday(isoWeekday = it) })
        assertEquals(listOf(1, 1, 7), listOf(HLWeekStart.monday, HLWeekStart.auto, HLWeekStart.sunday).map { it.isoWeekday })
    }

    @Test
    fun `a date is chosen on the calendar of the device unless a day is pinned, and the chips only change their order`() {
        assertNull(WeekStartCalendarModifier.firstDay(stored = null))
        assertNull(WeekStartCalendarModifier.firstDay(stored = HLWeekStart.auto))
        assertEquals(DayOfWeek.MONDAY, WeekStartCalendarModifier.firstDay(stored = HLWeekStart.monday))
        assertEquals(DayOfWeek.SATURDAY, WeekStartCalendarModifier.firstDay(stored = HLWeekStart.saturday))
        assertEquals(CadenceWeekdayChips.order, CadenceWeekdayChips.order(firstWeekday = 2))
        assertEquals(listOf(Weekday.sun, Weekday.mon, Weekday.tue, Weekday.wed, Weekday.thu, Weekday.fri, Weekday.sat), CadenceWeekdayChips.order(firstWeekday = 1))
    }

    @Test
    fun `the account carries both fields, an older one neither`() {
        fun prefs(json: String) = hlJson.decodeFromString(AuthMeServerPrefs.serializer(), json).let { it.weekStart to it.weekStartDay }
        assertEquals("SUNDAY" to 7, prefs("""{"avatarUrl":null,"weekStart":"SUNDAY","weekStartDay":7}"""))
        assertEquals(null to null, prefs("""{"avatarUrl":null}"""))
    }
}
