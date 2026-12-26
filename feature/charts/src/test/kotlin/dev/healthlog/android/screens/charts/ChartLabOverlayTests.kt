package dev.healthlog.android.screens.charts

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SameTimeBaselineType
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineLabReport
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.InsightsChartExtras
import dev.healthlog.android.screens.insights.sub.SameTimeBaselineBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawing rules of `LabLinesTests.swift`; the model has its own in the data module. */
class ChartLabOverlayTests : ScreensTest() {
    private fun point(id: String, day: String, value: Double, status: LabRangeStatus = LabRangeStatus.inRange) = TimelineLabPoint(id = id, date = day, value = value, rangeStatus = status)

    private val points = listOf(
        point("a", "2026-09-01", 5.2), point("b", "2026-10-02", 6.1, LabRangeStatus.above), point("c", "2026-10-02", 5.4),
        point("d", "2026-10-20", 3.8, LabRangeStatus.below), point("e", "2026-11-03", 5.0, LabRangeStatus.unknown),
    )

    @Test
    fun `two readings of one day stay two points, never a mean`() {
        val plotted = ChartLabOverlay.plotted(points)
        assertEquals(listOf("a", "b", "c", "d", "e"), plotted.map { it.id })
        val sameDay = plotted.filter { it.point.date == "2026-10-02" }
        assertEquals(setOf(6.1, 5.4), sameDay.map { it.point.value }.toSet())
        assertEquals("three hours apart, around noon", 3 * 3600L, sameDay[1].date.epochSecond - sameDay[0].date.epochSecond)
        assertEquals("a day that cannot be read is left out", emptyList<ChartLabOverlay.Plotted>(), ChartLabOverlay.plotted(listOf(point("x", "soon", 1.0))))
    }

    @Test
    fun `above is a triangle up, below one down, an unknown word no verdict`() {
        assertEquals(
            listOf("circle.fill", "arrowtriangle.up.fill", "circle.fill", "arrowtriangle.down.fill", "circle.fill"),
            points.map { ChartLabOverlay.symbolName(it.rangeStatus) },
        )
    }

    @Test
    fun `the range is on the axis even where no point reaches it`() {
        val domain = ChartLabOverlay.valueDomain(points.take(1), TimelineLabBand(low = 4.0, high = 5.6))
        assertTrue(domain.start < 4.0 && domain.endInclusive > 5.6)
        assertEquals("one value has room around it", 5.2, ChartLabOverlay.valueDomain(points.take(1), null).let { (it.start + it.endInclusive) / 2 }, 1e-9)
        assertEquals(0.0..1.0, ChartLabOverlay.valueDomain(emptyList(), null))
    }

    @Test
    fun `left out readings get one line with their count`() {
        assertEquals("one and two have words of their own", 2, setOf(ChartLabOverlay.excludedLine(1), ChartLabOverlay.excludedLine(2)).size)
        assertTrue("2" in ChartLabOverlay.excludedLine(2))
        assertFalse("%" in ChartLabOverlay.excludedLine(2))
    }

    @Test
    fun `a point is spoken with its value and the verdict of the server`() {
        val spoken = ChartLabOverlay.spokenValue(points[1], unit = "%")
        assertTrue(spoken, spoken.startsWith("6,1") && "%" in spoken)
        assertEquals("the verdicts are told apart", 3, setOf(1, 2, 3).map { ChartLabOverlay.spokenValue(points[it], unit = "").substringAfterLast(", ") }.toSet().size)
        assertEquals("2. Oktober 2026", ChartLabOverlay.dayText("2026-10-02"))
    }

    @Test
    fun `a report without a title is called a report`() {
        assertEquals("Labor Oktober", ChartLabPointDetail.reportTitle(TimelineLabReport("doc1", "Labor Oktober")))
        assertEquals(ChartLabPointDetail.reportTitle(TimelineLabReport("d", null)), ChartLabPointDetail.reportTitle(TimelineLabReport("d", "  ")))
        assertTrue(ChartLabPointDetail.reportTitle(TimelineLabReport("d", "  ")).isNotBlank())
    }

    @Test
    fun `only with the timeline switched on and a server that has the values`() {
        assertTrue(InsightsChartExtras.labOverlayAvailable("1.46.3", timelineModule = true))
        assertTrue(InsightsChartExtras.labOverlayAvailable("1.47.0", timelineModule = true))
        assertFalse(InsightsChartExtras.labOverlayAvailable("1.47.0", timelineModule = false))
        assertFalse(InsightsChartExtras.labOverlayAvailable("1.47.0", timelineModule = null))
        assertFalse(InsightsChartExtras.labOverlayAvailable("1.46.2", timelineModule = true))
        assertFalse(InsightsChartExtras.labOverlayAvailable(null, timelineModule = true))
    }

    @Test
    fun `the comparison with this hour stands on the pages of its four measurements`() {
        assertEquals(SameTimeBaselineType.activitySteps, SameTimeBaselineBlock.supportedType(MetricKind.steps))
        assertEquals(SameTimeBaselineType.activeEnergyBurned, SameTimeBaselineBlock.supportedType(MetricKind.activeEnergy))
        assertEquals(SameTimeBaselineType.walkingRunningDistance, SameTimeBaselineBlock.supportedType(MetricKind.distanceWalkingRunning))
        assertEquals(SameTimeBaselineType.flightsClimbed, SameTimeBaselineBlock.supportedType(MetricKind.flightsClimbed))
        assertNull(SameTimeBaselineBlock.supportedType(MetricKind.pulse))
    }
}
