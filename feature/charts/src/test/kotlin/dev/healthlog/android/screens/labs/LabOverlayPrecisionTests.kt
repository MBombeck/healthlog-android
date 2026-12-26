package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.charts.ChartLabOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How many digits a lab value under a chart keeps. */
class LabOverlayPrecisionTests : ScreensTest() {
    private fun point(value: Double, printed: Double? = null) =
        TimelineLabPoint(id = "p", date = "2026-11-05", value = value, sourceValue = printed, rangeStatus = LabRangeStatus.inRange)

    @Test
    fun `a value converted from 200 keeps three digits that count`() =
        assertEquals("5,17 mmol/L", ChartLabOverlay.valueText(point(5.17, printed = 200.0), unit = "mmol/L"))

    @Test
    fun `a small stored reading without a printed figure is not shown as zero`() =
        assertEquals("0,004 mIU/L", ChartLabOverlay.valueText(point(0.004), unit = "mIU/L"))

    @Test
    fun `the same digits are spoken`() =
        assertTrue(ChartLabOverlay.spokenValue(point(5.17, printed = 200.0), unit = "mmol/L").startsWith("5,17 mmol/L, "))
}
