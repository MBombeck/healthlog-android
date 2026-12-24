package dev.healthlog.android.services.personalrecords

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** From `StreakComputerTests.swift`. The words of a record are in the catalogue and are checked there. */
class StreakComputerTests {
    private val calendar = Calendar(ZoneId.of("Europe/Berlin"))
    private val start = calendar.startOfDay(Instant.ofEpochSecond(1_716_000_000))

    private fun day(offset: Int, hour: Int = 0): Instant = calendar.dateByAddingDays(offset, to = start).addingTimeInterval(hour * 3600.0)

    private fun points(vararg values: Pair<Int, Int>): List<SeriesPoint> =
        values.map { (offset, value) -> SeriesPoint(id = "p$offset", at = day(offset), value = value.toDouble()) }

    private fun derive(points: List<SeriesPoint>, kind: MetricKind = MetricKind.steps): Map<String, PersonalRecordDTO> =
        StreakComputer.derive(points = points, kind = kind, userId = "u1", now = start, calendar = calendar).associateBy { it.id }

    private fun streak(points: List<SeriesPoint>): PersonalRecordDTO? = derive(points)["client.steps.streak"]

    @Test
    fun emptySeriesReturnsEmpty() = assertEquals(emptyMap<String, PersonalRecordDTO>(), derive(emptyList()))

    /** The pulse has a series, but a row of days means nothing for it. */
    @Test
    fun unsupportedKindReturnsEmpty() = assertEquals(emptyMap<String, PersonalRecordDTO>(), derive(points(0 to 80), kind = MetricKind.pulse))

    /** The account is in Berlin, the phone on the Canaries. The total of a day begins for the phone the evening before. */
    @Test
    fun `a total counts for the day it is of`() {
        val canaries = Calendar(ZoneId.of("Atlantic/Canary"))
        val totals = (22..24).map { day ->
            SeriesPoint(id = "p$day", at = Instant.parse("2026-12-${day - 1}T23:00:00Z"), value = 12_000.0, dayKey = "2026-12-$day")
        }
        val streak = StreakComputer.derive(points = totals, kind = MetricKind.steps, userId = "u1", now = Instant.parse("2026-12-24T12:00:00Z"), calendar = canaries)
            .single { it.id == "client.steps.streak" }
        assertEquals(3.0, streak.value, 0.0)
        assertEquals("2026-12-24", canaries.day(streak.achievedAt).toString())
    }

    @Test
    fun singleDayProducesBestDayOnly() {
        val best = derive(points(0 to 18_500)).values.single()
        assertEquals("client.steps.best", best.id)
        assertEquals(18_500.0, best.value, 0.0)
        assertEquals("ACTIVITY_STEPS", best.metricType)
        assertEquals(PersonalRecordDTO.Direction.max, best.direction)
        assertEquals("steps", best.unit)
    }

    @Test
    fun consecutiveHighDaysProduceStreak() {
        val records = derive(points(0 to 12_000, 1 to 12_000, 2 to 12_000))
        assertEquals(setOf("client.steps.best", "client.steps.streak"), records.keys)
        assertEquals(3.0, records["client.steps.streak"]?.value)
    }

    @Test
    fun gapBreaksStreak() =
        assertEquals(4.0, streak(points(0 to 11_000, 1 to 10_500, 2 to 4000, 3 to 12_000, 4 to 12_500, 5 to 11_200, 6 to 13_000))?.value)

    @Test
    fun calendarGapBreaksStreak() = assertEquals(2.0, streak(points(0 to 12_000, 1 to 12_000, 3 to 12_000, 4 to 12_000))?.value)

    @Test
    fun belowThresholdProducesBestDayOnly() {
        val best = derive(points(0 to 4500, 1 to 4500, 2 to 4500, 3 to 4500, 4 to 4500)).values.single()
        assertEquals("client.steps.best" to 4500.0, best.id to best.value)
    }

    @Test
    fun bestDayIgnoresZeros() {
        val best = derive(points(0 to 0, 1 to 8400)).values.first()
        assertEquals(8400.0 to "p1", best.value to best.sourceMeasurementId)
    }

    /** Two days with the same number: the earlier one is the record. */
    @Test
    fun bestDayIsTheFirstOfEqualOnes() = assertEquals(day(1), derive(points(0 to 4000, 1 to 8400, 2 to 8400)).values.first().achievedAt)

    @Test
    fun singleDayStreakSuppressed() = assertEquals(setOf("client.steps.best"), derive(points(0 to 12_000, 5 to 11_000)).keys)

    @Test
    fun streakAchievedAtIsRunEnd() =
        assertEquals(day(3), streak(points(0 to 12_000, 1 to 12_000, 2 to 12_000, 3 to 12_000))?.achievedAt)

    @Test
    fun defensiveSort() = assertEquals(3.0, streak(points(2 to 12_000, 0 to 12_000, 1 to 12_000))?.value)

    /** The server sends a row for each reading and not for each day. The largest row is not the best day. */
    @Test
    fun multipleRowsPerDayAreSummed() {
        val march = calendar.date(year = 2024, month = 3, day = 14)
        val may = calendar.date(year = 2024, month = 5, day = 15)
        fun row(id: String, day: Instant, hour: Int, value: Double) = SeriesPoint(id = id, at = day.addingTimeInterval(hour * 3600.0), value = value)
        val best = derive(
            listOf(row("morning", march, 8, 4123.0), row("noon", march, 13, 3500.0), row("evening", march, 19, 3220.0), row("may", may, 12, 8123.0)),
        ).getValue("client.steps.best")
        assertEquals(10_843.0 to march, best.value to best.achievedAt)
    }

    @Test
    fun streakRunsOnDailyTotal() {
        val twice = (0 until 3).flatMap { offset ->
            listOf(8, 19).map { hour -> SeriesPoint(id = "$offset-$hour", at = day(offset, hour), value = 6000.0) }
        }
        assertEquals(3.0, streak(twice)?.value)
    }

    @Test
    fun singleDayMultipleRowsCollapseToOneBucket() {
        val rows = listOf(0 to 5000.0, 10 to 7000.0, 18 to 3000.0).map { (hour, value) -> SeriesPoint(id = "$hour", at = day(0, hour), value = value) }
        val best = derive(rows).values.single()
        assertEquals(15_000.0 to start, best.value to best.achievedAt)
        assertNull(streak(rows))
    }
}
