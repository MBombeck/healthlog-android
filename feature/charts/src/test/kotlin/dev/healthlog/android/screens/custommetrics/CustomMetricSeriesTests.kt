package dev.healthlog.android.screens.custommetrics

import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricFormat
import dev.healthlog.android.screens.ScreensTest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A value that is missing never counts as a zero. */
class CustomMetricSeriesTests : ScreensTest() {
    private val now = Instant.ofEpochSecond(1_780_000_000)
    private val metric = CustomMetricDTO(id = "cm-1", name = "Griffkraft", unit = "kg", targetLow = 40.0, targetHigh = 60.0)

    private fun entry(id: String, value: Double?, daysAgo: Long) = entry(id, value, now.minus(daysAgo, ChronoUnit.DAYS).toString())
    private fun entry(id: String, value: Double?, at: String) = CustomMetricEntryDTO(id = id, customMetricId = "cm-1", value = value, unit = "kg", measuredAt = at)
    private fun windowed(range: HLTimeRange, vararg entries: CustomMetricEntryDTO) = CustomMetricSeries.windowed(entries.toList(), range, now).map { it.id }

    @Test
    fun `a period keeps what lies in it, and a value whose time cannot be read`() {
        val entries = arrayOf(entry("a", 50.0, 1), entry("b", 51.0, 10), entry("c", 52.0, 120), entry("d", 53.0, 240), entry("broken", 1.0, "not-a-date"))
        assertEquals(listOf("a", "broken"), windowed(HLTimeRange.week, *entries))
        assertEquals(listOf("a", "b", "broken"), windowed(HLTimeRange.month, *entries))
        assertEquals(listOf("a", "b", "c", "broken"), windowed(HLTimeRange.sixMonths, *entries))
        assertEquals(5, windowed(HLTimeRange.all, *entries).size)
    }

    @Test
    fun `figures come from numbers alone`() {
        val stats = CustomMetricSeries.stats(listOf(entry("a", 40.0, 1), entry("b", 60.0, 2), entry("none", null, 3)))
        assertEquals(listOf(2.0, 40.0, 60.0, 50.0), listOf(stats!!.count.toDouble(), stats.min, stats.max, stats.mean))
        assertNull(CustomMetricSeries.stats(listOf(entry("none", null, 1))))
        assertNull(CustomMetricSeries.stats(emptyList()))
        assertEquals(listOf("num", "zero"), CustomMetricSeries.valueBearing(listOf(entry("num", 50.0, 1), entry("zero", 0.0, 2), entry("none", null, 3))).map { it.id })
        fun median(vararg values: Double) = CustomMetricSeries.median(values.map { entry("m", it, 1) })
        assertEquals(20.0, median(10.0, 90.0, 20.0)!!, 0.0)
        assertEquals(15.0, median(10.0, 20.0)!!, 0.0)
        assertNull(median())
    }

    @Test
    fun `a point needs a value and a time`() {
        val points = CustomMetricSeries.chartPoints(listOf(entry("ok", 50.0, 1), entry("none", null, 2), entry("broken", 50.0, "not-a-date")))
        assertEquals(listOf("ok"), points.map { it.id })
    }

    @Test
    fun `how many lie in the range, a count and no grade`() {
        val entries = listOf(entry("in", 50.0, 1), entry("edge", 40.0, 2), entry("out", 70.0, 3), entry("none", null, 4))
        assertEquals(CustomMetricSeries.InBandCount(2, 3), CustomMetricSeries.inBandCount(entries, metric))
        assertNull(CustomMetricSeries.inBandCount(entries, metric.copy(targetLow = null, targetHigh = null)))
        assertNull(CustomMetricSeries.inBandCount(listOf(entry("none", null, 1)), metric))
    }

    @Test
    fun `the decimals are those the person chose, a mean has one at least`() {
        assertEquals(CustomMetricFormat.defaultFractionRange, CustomMetricSeries.fractionDigits(null))
        assertEquals(listOf(1..1, 6..6, 0..0), listOf(1, 9, -2).map { CustomMetricSeries.fractionDigits(it) })
        assertEquals(0..1, CustomMetricSeries.statisticFractionDigits(0))
        assertEquals(0..3, CustomMetricSeries.statisticFractionDigits(3))
        assertEquals(5, CustomMetricDetailScreen.inlinePreviewCount)
    }

    @Test
    fun `a bound that is no number is refused instead of emptied`() {
        fun check(low: String, high: String = "", decimals: String = "") = CustomMetricEditorSheet.unreadableInput(low, high, decimals, Locale.GERMANY)
        assertNull(check("-0,125", "4"))
        assertNull(check(" "))
        assertEquals("customMetric.validation.targetNotNumber", check("vier"))
        assertEquals("customMetric.validation.decimals", check("", decimals = "1,5"))
        assertEquals("0,125", CustomMetricEditorSheet.initialText(0.125))
        assertEquals("", CustomMetricEditorSheet.initialText(null))
    }
}
