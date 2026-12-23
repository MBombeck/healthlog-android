package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class ComplianceBandTests {
    @Test
    fun `the bands and their edges`() {
        for (percent in listOf(70, 75, 90, 100)) assertEquals(ComplianceBand.good, ComplianceBand.band(forPercent = percent))
        for (percent in listOf(40, 55, 69)) assertEquals(ComplianceBand.warn, ComplianceBand.band(forPercent = percent))
        for (percent in listOf(39, 0, -5)) assertEquals(ComplianceBand.bad, ComplianceBand.band(forPercent = percent))
    }

    @Test
    fun `ratio and percent agree`() {
        assertEquals(ComplianceBand.band(forPercent = 69), ComplianceBand.bandForRatio(0.699))
        assertEquals(ComplianceBand.band(forPercent = 39), ComplianceBand.bandForRatio(0.399))
        for (percent in 0..100) assertEquals("$percent", ComplianceBand.band(forPercent = percent), ComplianceBand.bandForRatio(percent / 100.0))
    }

    @Test
    fun `good is graphite, not green`() {
        assertEquals(HLText.primary, ComplianceBand.good.color)
        assertEquals(HLColor.statusWarn, ComplianceBand.warn.color)
        assertEquals(HLColor.statusBad, ComplianceBand.bad.color)
    }
}
