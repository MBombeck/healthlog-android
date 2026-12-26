package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.models.cycle.CycleProjectedCycle
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleCalendarV1391Tests.swift: what a day of the calendar says beside its marks. */
class CycleCalendarV1391Tests : WellbeingTest() {
    private fun day(fields: String = ""): CalendarDayDTO = hlJson.decodeFromString("""{"date":"2026-09-20","phase":"FOLLICULAR","cycleDay":4,"periodEndable":true$fields}""")

    private fun spoken(day: CalendarDayDTO) = CycleCalendarGrid.accessibilityLabel("2026-09-20", isToday = false, dto = day, locale = Locale.ENGLISH)

    @Test
    fun intercourse() {
        val day = day(""","sexualActivity":true""")
        assertTrue(localized("cycle.calendar.a11y.intercourse") in spoken(day))
        assertTrue(CycleCalendarGrid.otherEntryLabels(day).isEmpty())
    }

    /** A day with only a test, contraception, spotting or a note is not an empty one. */
    @Test
    fun otherEntries() {
        val day = day(""","intermenstrualBleeding":true,"pregnancyTest":"NEGATIVE","contraceptive":"ORAL","hasNote":true""")
        val others = CycleCalendarGrid.otherEntryLabels(day)
        assertEquals(
            listOf("cycle.capture.intermenstrualBleeding.label", "cycle.capture.pregnancyTest.label", "cycle.capture.contraceptive.label", "cycle.capture.note.header").map { localized(it) },
            others,
        )
        assertTrue(others.all { it in spoken(day) })
        assertEquals(3, CycleCalendarGrid.otherEntryLabels(day(""","basalBodyTempC":36.6,"cervicalMucus":"CREAMY","cervixPosition":"HIGH"""")).size)
    }

    @Test
    fun olderServer() {
        val day = day()
        assertFalse(day.sexualActivity || day.hasNote)
        assertEquals("Sunday, Sep 20", spoken(day))
    }

    @Test
    fun malformedTolerated() {
        val day = day(""","sexualActivity":"yes","hasNote":7,"pregnancyTest":3""")
        assertFalse(day.sexualActivity || day.hasNote)
        assertNull(day.pregnancyTest)
        assertEquals("2026-09-20", day.date)
    }

    /** One day reads as one date, several as a span. */
    @Test
    fun windowOfAProjectedCycle() {
        val single = CycleUpcomingCard.window(CycleProjectedCycle(k = 2, start = "2026-12-29", bandStart = "2026-12-29", bandEnd = "2026-12-29"))
        val band = CycleUpcomingCard.window(CycleProjectedCycle(k = 2, start = "2026-12-29", bandStart = "2026-12-25", bandEnd = "2027-01-02"))
        fun day(key: String) = checkNotNull(CyclePredictionSummary.formatted(key))
        assertEquals(day("2026-12-29"), single)
        assertEquals(CyclePredictionSummary.span("2026-12-25", "2027-01-02"), band)
    }

    /** The year stands in the head of the month. */
    @Test
    fun aDayIsReadWithItsWeekdayAndMonth() {
        assertEquals("Thursday, Dec 24", CycleCalendarGrid.accessibilityLabel("2026-12-24", isToday = false, dto = null, locale = Locale.ENGLISH))
        assertEquals("Thursday, Dec 24, ${localized("cycle.legend.today")}", CycleCalendarGrid.accessibilityLabel("2026-12-24", isToday = true, dto = null, locale = Locale.ENGLISH))
    }
}
