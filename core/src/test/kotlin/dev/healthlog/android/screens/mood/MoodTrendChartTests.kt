package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/MoodTrendChartTests.swift. */
class MoodTrendChartTests {
    private val calendar = Calendar(ZoneOffset.UTC)
    private val anchor = Instant.ofEpochSecond(1_700_000_000)

    private fun day(daysAgo: Int): Instant = calendar.dateByAddingDays(-daysAgo, to = calendar.startOfDay(anchor))

    private fun series(daysAgo: Iterable<Int>, score: Double) = daysAgo.map { MoodTrendSeries.Point(day(it), score) }

    @Test
    fun maRequiresSevenDays() = assertTrue(MoodTrendSeries.movingAverage(series(5 downTo 0, score = 3.0), calendar).isEmpty())

    /** The first three days have fewer than four in their week. */
    @Test
    fun maFlat() {
        val average = MoodTrendSeries.movingAverage(series(9 downTo 0, score = 4.0), calendar)
        assertEquals(7, average.size)
        for (point in average) assertEquals(4.0, point.score, 0.0001)
    }

    /** Three days before the gap give no point, the four after it one. */
    @Test
    fun maSkipsSparseWindows() {
        val average = MoodTrendSeries.movingAverage(series(listOf(12, 11, 10, 3, 2, 1, 0), score = 3.0), calendar)
        assertEquals(listOf(day(0)), average.map { it.date })
    }

    private fun naiveMovingAverage(series: List<MoodTrendSeries.Point>): List<MoodTrendSeries.Point> = series.mapNotNull { point ->
        val windowStart = calendar.dateByAddingDays(-6, to = point.date)
        val window = series.filter { it.date >= windowStart && it.date <= point.date }
        if (window.size < 4) null else MoodTrendSeries.Point(point.date, window.sumOf { it.score } / window.size)
    }

    /** Two years with gaps of up to five days: the pass over the series says what the filter at each point says. */
    @Test
    fun slidingWindowMatchesReference() {
        val random = Random(1427)
        val series = generateSequence(730) { it - random.nextInt(1, 6) }.takeWhile { it >= 0 }.map { MoodTrendSeries.Point(day(it), random.nextInt(1, 6).toDouble()) }.toList()
        val fast = MoodTrendSeries.movingAverage(series, calendar)
        val reference = naiveMovingAverage(series)
        assertEquals(reference.map { it.date }, fast.map { it.date })
        assertTrue(fast.isNotEmpty())
        for ((one, other) in fast.zip(reference)) assertEquals(other.score, one.score, 1e-9)
    }

    @Test
    fun trendSeriesDerivesOnce() {
        val entries = (0 until 10).flatMap { listOf(MoodTrendChart.Entry(day(it).plusSeconds(3600), score = 2), MoodTrendChart.Entry(day(it).plusSeconds(7200), score = 4)) }
        val series = MoodTrendSeries.of(entries, calendar)
        assertEquals(List(10) { 3.0 }, series.daily.map { it.score })
        assertEquals(series.daily.map { it.date }.sorted(), series.daily.map { it.date })
        assertEquals(7, series.movingAverage.size)
        assertEquals(3.0, checkNotNull(series.mean), 0.0)
        assertNull(MoodTrendSeries.of(emptyList(), calendar).mean)
    }

    @Test
    fun periodFilter() {
        val entries = listOf(
            MoodEntry(id = "a", recordedAt = day(5), score = 3),
            MoodEntry(id = "b", recordedAt = day(40), score = 4),
            MoodEntry(id = "c", recordedAt = day(200), score = 5),
        )
        fun kept(period: MoodPeriod) = period.filter(entries, now = anchor, calendar = calendar).map { it.id }
        assertEquals(listOf("a"), kept(MoodPeriod.month))
        assertEquals(listOf("a", "b"), kept(MoodPeriod.sixMonths))
        assertEquals(listOf("a", "b", "c"), kept(MoodPeriod.year))
    }
}
