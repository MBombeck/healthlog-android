package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLChartAXTests {
    private fun singleSeries(points: List<HLChartAX.Point>) =
        HLChartAX.singleSeries("Stimmung", "Ø 4", xAxisTitle = "Tag", yAxisTitle = "Wert", seriesName = "Stimmung", points = points)

    @Test
    fun `one series gives a complete descriptor whose axis speaks the given labels`() {
        val descriptor = singleSeries(listOf(HLChartAX.Point(0.0, 3.0, "Mo"), HLChartAX.Point(1.0, 4.0, "Di"), HLChartAX.Point(2.0, 5.0, "Mi")))
        assertEquals("Stimmung", descriptor.title)
        assertEquals("Ø 4", descriptor.summary)
        assertEquals(listOf(3), descriptor.series.map { it.dataPoints.size })
        assertEquals("Mo", descriptor.xAxis.valueDescriptionProvider(0.0))
        assertEquals("Mi", descriptor.xAxis.valueDescriptionProvider(2.0))
        assertEquals("", descriptor.xAxis.valueDescriptionProvider(Double.NaN))
        assertEquals("4", descriptor.yAxis.valueDescriptionProvider(4.0))
    }

    @Test
    fun `equal values and no values still give a range`() {
        val flat = singleSeries(listOf(HLChartAX.Point(0.0, 3.0, "Mo"), HLChartAX.Point(1.0, 3.0, "Di")))
        assertEquals(3.0..4.0, flat.yAxis.range)
        val empty = singleSeries(emptyList())
        assertEquals(0.0..1.0, empty.xAxis.range)
        assertTrue(empty.series.single().dataPoints.isEmpty())
    }

    @Test
    fun `several series give one descriptor each`() {
        val descriptor = HLChartAX.multiSeries(
            "BP", "x", xAxisTitle = "x", yAxisTitle = "mmHg", xRange = 0.0..1.0, yRange = 60.0..140.0,
            series = listOf(
                HLChartAX.Series("Sys", listOf(0.0 to 120.0, 1.0 to 125.0), continuous = true),
                HLChartAX.Series("Dia", listOf(0.0 to 80.0, 1.0 to 82.0), continuous = true),
            ),
        )
        assertEquals(listOf("Sys", "Dia"), descriptor.series.map { it.name })
    }
}
