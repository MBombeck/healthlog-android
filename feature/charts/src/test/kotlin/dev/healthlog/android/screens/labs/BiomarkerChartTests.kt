package dev.healthlog.android.screens.labs

import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiomarkerChartTests : ScreensTest() {
    private fun point(value: Double, printed: Double? = null) = BiomarkerChart.DatedValue("p", Instant.EPOCH, value, printed)

    @Test
    fun `a value keeps its digits, one of an own metric has the decimals of the metric`() {
        assertEquals("0,004", BiomarkerChart.valueText(point(0.004), null))
        assertEquals("201", BiomarkerChart.valueText(point(5.2 * 38.67, printed = 5.2), null))
        assertEquals("7,50", BiomarkerChart.valueText(point(7.5), 2..2))
    }

    @Test
    fun `the axis is named by its unit, or as a value`() {
        assertEquals("mg/dL", BiomarkerChart.valueAxisTitle("mg/dL"))
        assertEquals(localized("biomarker.detail.chart.ax.valueAxis"), BiomarkerChart.valueAxisTitle(""))
        assertEquals("0,0123 mg/dL", BiomarkerChart.spokenValue(0.012345, "mg/dL"))
    }

    @Test
    fun `the axis begins at zero and goes below it only for a value that is there`() {
        assertEquals(0.0, BiomarkerChart.valueDomain(listOf(40.0, 60.0)).start, 0.0)
        val both = BiomarkerChart.valueDomain(listOf(-3.0, 8.0))
        assertTrue("$both", both.start <= -3.0 && both.endInclusive >= 8.0)
        val below = BiomarkerChart.valueDomain(listOf(-3.0, -8.0))
        assertEquals(0.0, below.endInclusive, 0.0)
        assertTrue("$below", below.start <= -8.0)
    }
}
