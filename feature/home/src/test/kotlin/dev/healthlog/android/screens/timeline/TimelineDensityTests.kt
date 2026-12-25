package dev.healthlog.android.screens.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.screens.RuleTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows and columns by window and text size. */
class TimelineDensityTests : RuleTest() {
    @Test
    fun `a window under 480 gets the short rows, and held across the lanes and three lines fit at once`() {
        assertEquals(listOf(TimelineDensity.short, TimelineDensity.regular, TimelineDensity.regular), listOf(402, 874, 0).map { TimelineDensity.forHeight(it.dp) })
        val short = TimelineDensity.short
        val used = HLSpace.xs + TimelineMetrics.axisHeight + short.laneRow * 9 + (HLSpace.xs * 2 + 1.dp) + short.valueRow * 3
        assertTrue(used <= (402 - 44 - 21).dp)
    }

    @Test
    fun `the columns never ask for more than their width`() {
        for (width in listOf(320f, 370.33f, 402f, 600f, 669.67f, 750.5f, 794f, 1032f, 1376f)) for (density in listOf(TimelineDensity.regular, TimelineDensity.short)) {
            val columns = TimelineBoardView.boardColumns(width.dp, density)
            assertTrue("$width", (columns.inset * 2 + columns.label + HLSpace.md + columns.plot).value <= width + 0.01f && columns.plot >= 0.dp)
        }
    }

    @Test
    fun `held across the bar of the periods is as wide as six of its longest label`() {
        val measure: (String) -> Dp = { (it.length * 9).dp }
        for (last in listOf("Alle", "All", "Alles")) {
            val labels = listOf("W", "M", "3M", "6M", "J", last)
            val width = TimelinePeriodBarWidth.minimum(labels, measure)
            val segment = (width - HLSpace.xs * 2 - HLSpace.lg * 2) / labels.size
            assertTrue(labels.all { segment >= measure(it) + HLSpace.xs * 2 })
            assertTrue(TimelinePeriodBarWidth.minimum(labels.map { if (it == last) "A" else it }, measure) < width)
        }
    }

    @Test
    fun `rows grow with the text`() {
        val base = TimelineDensity.regular
        assertEquals(base, base.scaled(DynamicTypeSize.large))
        for (size in listOf(DynamicTypeSize.accessibility1, DynamicTypeSize.accessibility3, DynamicTypeSize.accessibility5)) {
            val scaled = base.scaled(size)
            assertTrue(scaled.laneRow >= TimelineDensity.nameLineHeight(size) + TimelineMetrics.barHeight + HLSpace.xxs + 1.dp)
            assertTrue(scaled.valueRow > base.valueRow)
            assertEquals(TimelineLayoutStyle.stacked, TimelineLayoutStyle.style(1032.0, isAccessibilitySize = size.isAccessibilitySize))
        }
    }

    @Test
    fun `the page heads itself at every height but the short one, and never in the full screen`() {
        for (height in listOf(1032, 678, 0)) assertTrue(TimelinePage.headsItself(TimelineDensity.forHeight(height.dp), inCover = false))
        assertFalse(TimelinePage.headsItself(TimelineDensity.forHeight(402.dp), inCover = false))
        for (density in listOf(TimelineDensity.regular, TimelineDensity.short)) assertFalse(TimelinePage.headsItself(density, inCover = true))
    }
}
