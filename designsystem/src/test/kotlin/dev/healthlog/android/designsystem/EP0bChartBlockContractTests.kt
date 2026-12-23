package dev.healthlog.android.designsystem

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chart blocks, with HLChartScrubberTests. */
class EP0bChartBlockContractTests {
    private val berlin = Calendar(ZoneId.of("Europe/Berlin"))

    @Test
    fun `the scrub callout speaks date, value, unit and the record note`() {
        assertEquals("Mo., 3. Nov., 61 bpm", HLScrubCallout.spokenText("Mo., 3. Nov.", "61", "bpm", marksRecord = false))
        assertEquals("Mo., 4", HLScrubCallout.spokenText("Mo.", "4", null, marksRecord = false))
        assertEquals("Mo., 61 bpm, Personal best", HLScrubCallout.spokenText("Mo.", "61", "bpm", marksRecord = true))
    }

    @Test
    fun `the metric callout formats through the account formatter`() {
        val units = UnitPreferences.standard
        val single = SeriesPoint(id = "a", at = Instant.EPOCH, value = 61.0, secondary = null)
        assertEquals(
            MetricValueFormatter.formatScalar(61.0, MetricKind.pulse, units, glucose = MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose),
            HLSeriesPointCallout.value(single, MetricKind.pulse, units),
        )
        val pressure = SeriesPoint(id = "b", at = Instant.EPOCH, value = 128.0, secondary = 82.0)
        assertEquals(MetricValueFormatter.formatBloodPressure(128.0, 82.0, units), HLSeriesPointCallout.value(pressure, MetricKind.bloodPressure, units))
    }

    @Test
    fun `value labels are numbers unless the chart names words`() {
        assertEquals("", HLChartAxis.valueLabel(null, null))
        assertEquals(HLValueFormat.number(60.0, fractionDigits = 0..1), HLChartAxis.valueLabel(60.0, null))
        assertEquals("Super", HLChartAxis.valueLabel(2.0) { if (it > 1) "Super" else "Lausig" })
    }

    @Test
    fun `a band is its two edges, the label on the upper one`() {
        val band = HLChartReferenceLines.band(50.0, 60.0, unit = "bpm", label = "Ziel")
        assertEquals(listOf(SeriesReferenceLine.Kind.lower, SeriesReferenceLine.Kind.upper), band.lines.map { it.kind })
        assertEquals(listOf(50.0, 60.0), band.values)
        assertEquals(listOf("", "Ziel"), band.lines.map { it.label })
        assertTrue(band.lines.all { HLReferenceLineStyle(it).isDashed })
    }

    @Test
    fun `an open band draws its one edge with the label, an edge without a value draws nothing`() {
        assertEquals(listOf(SeriesReferenceLine.Kind.upper), HLChartReferenceLines.band(null, 5.7, "%", "Grenze").lines.map { it.kind })
        assertEquals(listOf("Grenze"), HLChartReferenceLines.band(30.0, null, "ng/ml", "Grenze").lines.map { it.label })
        assertTrue(HLChartReferenceLines.band(Double.NaN, Double.POSITIVE_INFINITY, "").lines.isEmpty())
        assertTrue(HLChartReferenceLines.none.lines.isEmpty())
    }

    @Test
    fun `a personal band is solid, tinted by edge`() {
        val styles = HLChartReferenceLines.band(70.0, 74.0, "kg", source = SeriesReferenceLine.Source.personal).lines.map { HLReferenceLineStyle(it) }
        assertEquals(listOf(false, false), styles.map { it.isDashed })
        assertEquals(listOf(HLReferenceLineStyle.TintRole.lower, HLReferenceLineStyle.TintRole.upper), styles.map { it.tintRole })
    }

    @Test
    fun `the callout snaps to the nearest reading`() {
        val points = (0 until 5).map { Instant.EPOCH.addingTimeInterval(it * 86400.0) }
        fun nearest(days: Double) = HLChartScrubber.nearest(Instant.EPOCH.addingTimeInterval(days * 86400), points) { it }?.let(points::indexOf)
        assertEquals(listOf(2, 1, 2, 0, 4), listOf(2.0, 1.4, 1.6, -10.0, 14.0).map(::nearest))
        assertEquals(null, HLChartScrubber.nearest(Instant.EPOCH, emptyList<Instant>()) { it })
    }

    @Test
    fun `the dates of an axis stand on whole steps, clear of both edges`() {
        assertEquals(HLChartDateAxis.Step(HLChartDateAxis.Component.weekOfYear, 1), HLChartDateAxis.step(forSpan = 30 * 86400.0))
        val end = Instant.parse("2026-11-14T08:00:00Z")
        for (days in listOf(1, 7, 30, 180, 365, 3650)) {
            val start = end.addingTimeInterval(-days * 86400.0)
            val ticks = HLChartDateAxis.ticks(start, end, berlin)
            assertTrue("$days days: ${ticks.size}", ticks.size in 2..4)
            val margin = days * 86400L / 8
            assertTrue(ticks.all { it >= start.plusSeconds(margin) && it <= end.minusSeconds(margin) })
            assertEquals(ticks.sorted(), ticks)
            assertTrue(ticks.all { it.atZone(berlin.timeZone).minute == 0 })
        }
        assertTrue(HLChartDateAxis.ticks(end, end, berlin).isEmpty())
        assertFalse(HLChartDateAxis.showsLabel(1, DynamicTypeSize.xxLarge))
        assertTrue(HLChartDateAxis.showsLabel(1, DynamicTypeSize.xLarge))
    }
}
