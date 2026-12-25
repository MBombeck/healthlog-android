package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.Calendar
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Close by each reading, further back a week or a month with many of them as one row. */
class MeasurementBucketingTests : ScreensTest() {
    private val calendar = BucketCalendar(Calendar(berlin), DayOfWeek.MONDAY)

    // A Friday.
    private val now = LocalDateTime.of(2026, 5, 15, 14, 0)

    private fun LocalDateTime.instant(): Instant = atZone(berlin).toInstant()

    private fun reading(daysAgo: Int, from: LocalDateTime = now, value: Double = 80.0) =
        Measurement("m-$daysAgo", MetricKind.weight, from.minusDays(daysAgo.toLong()).instant(), MeasurementValue.Scalar(value))

    private fun sections(items: List<Measurement>, now: LocalDateTime = this.now) = MeasurementBucketing.sections(items, now.instant(), calendar)

    @Test
    fun `the last seven days stand reading by reading`() {
        val sections = sections((0..6).map { reading(it) })
        assertEquals(7, sections.size)
        assertTrue(sections.all { it is MeasurementSection.Day })
        assertTrue(sections(emptyList()).isEmpty())
    }

    @Test
    fun `a week with five readings stays open, one with six is a row`() {
        assertTrue(sections((8..12).map { reading(it) }).none { it is MeasurementSection.WeeklySummary })
        val sunday = LocalDateTime.of(2026, 5, 17, 14, 0)
        val week = sections((8..13).map { reading(it, sunday) }, sunday).single() as MeasurementSection.WeeklySummary
        assertEquals(LocalDateTime.of(2026, 5, 4, 0, 0).instant(), week.weekStart)
        assertEquals(6, week.items.size)
        assertEquals("KW 19", MeasurementBucketing.summaryTitle(week, sunday.instant(), calendar))
    }

    @Test
    fun `a month with more than twenty readings is a row, and the newest part leads`() {
        assertTrue(sections((100..124).map { reading(it) }).any { it is MeasurementSection.MonthlySummary })
        val dates = sections(listOf(100, 0, 30).map { reading(it) }).map { it.items.first().recordedAt }
        assertEquals(3, dates.size)
        assertEquals(dates.sortedDescending(), dates)
    }

    @Test
    fun `days of one week share a card, and the day stands in the row`() {
        val groups = MeasurementBucketing.groups(sections((0..6).map { reading(it) }), calendar)
        assertEquals(listOf("Diese Woche", "Letzte Woche"), groups.map { MeasurementBucketing.title(it.header, now.instant(), calendar) })
        assertEquals(listOf(5, 2), groups.map { it.sections.size })
        fun title(daysAgo: Long) = MeasurementBucketing.rowTitle(now.minusDays(daysAgo).instant(), now.instant(), calendar.calendar)
        assertEquals("Heute, 14:00", title(0))
        assertEquals("Gestern, 14:00", title(1))
        assertEquals("Mittwoch, 14:00", title(2))
    }

    @Test
    fun `days are cut in the zone of the account, wherever the phone is`() {
        clocks(account = berlin, phone = ZoneId.of("Asia/Tokyo"))
        // 23:30 in Berlin, the next morning in Tokyo.
        val late = Measurement("late", MetricKind.weight, LocalDateTime.of(2026, 11, 29, 23, 30).instant(), MeasurementValue.Scalar(80.0))
        val day = MeasurementBucketing.sections(listOf(late)).single() as MeasurementSection.Day
        assertEquals(LocalDateTime.of(2026, 11, 29, 0, 0).instant(), day.date)
        assertEquals("Gestern, 23:30", MeasurementBucketing.rowTitle(late.recordedAt))
    }
}

class SummaryStatsTests : ScreensTest() {
    private fun row(value: MeasurementValue, kind: MetricKind = MetricKind.weight) = Measurement("a", kind, Instant.EPOCH, value)

    @Test
    fun `mean, lowest and highest`() {
        val stats = SummaryStats.compute(listOf(80.0, 82.0, 84.0).map { row(MeasurementValue.Scalar(it)) })
        assertEquals(SummaryStats(3, 82.0, 80.0, 84.0, null, null, null), stats)
    }

    @Test
    fun `both halves of a pressure`() {
        val rows = listOf(120.0 to 78.0, 124.0 to 82.0).map { (sys, dia) -> row(MeasurementValue.BloodPressure(sys, dia), MetricKind.bloodPressure) }
        assertEquals(SummaryStats(2, 122.0, 120.0, 124.0, 80.0, 78.0, 82.0), SummaryStats.compute(rows))
        val row = MeasurementSummaryRow(MetricKind.bloodPressure, rows, UnitPreferences.standard)
        assertEquals("122/80 mmHg", row.meanText)
        assertEquals("120/78 bis 124/82 mmHg", row.rangeLine)
    }

    @Test
    fun `kinds nobody can name are counted and nothing is worked out`() {
        val rows = listOf(1.0, 900.0).map { row(MeasurementValue.Scalar(it), MetricKind.unknown) }
        assertEquals(2, SummaryStats.compute(rows).count)
        assertNull(SummaryStats.compute(rows).mean)
        assertNull(MeasurementSummaryRow(MetricKind.unknown, rows, UnitPreferences.standard).rangeLine)
    }
}
