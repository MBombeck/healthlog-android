package dev.healthlog.android.screens.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chart that fills the screen. What the session and the links do with it stands with the store. */
class TimelineFullChartTests {
    private val lines = TimelineFullChartLayout.TextLines(title = 20.dp, value = 16.dp)
    private val regular = TimelineDensity.regular

    private fun fit(
        height: Int, style: TimelineLayoutStyle = TimelineLayoutStyle.board, lanes: List<Int> = listOf(3, 1, 1), values: Int = 4,
        size: DynamicTypeSize = DynamicTypeSize.large, lines: TimelineFullChartLayout.TextLines = this.lines,
    ) = TimelineFullChartLayout.fit(height.dp, style, lanes, values, size, lines)

    @Test
    fun `the rows fill the height and never ask for more`() {
        for (style in TimelineLayoutStyle.entries) for (height in listOf(320, 381, 440, 466, 540, 669, 744, 834, 1032, 1133, 1376)) {
            val layout = fit(height, style)
            val used = TimelineFullChartLayout.contentHeight(layout.density, style, listOf(3, 1, 1), 4, lines)
            if (layout.scrolls) assertTrue("$style $height", used > height.dp) else assertTrue("$style $height $used", used <= height.dp && used > height.dp - 4.dp)
        }
    }

    @Test
    fun `with room the rows are those of the page, and the lines share what is left`() {
        val roomy = fit(834)
        assertFalse(roomy.scrolls || roomy.density.oneLineNames)
        assertEquals(regular.laneRow to HLSpace.xs, roomy.density.laneRow to roomy.density.rowPadding)
        assertTrue(roomy.density.valueRow > regular.valueRow)
        assertEquals(roomy.density.valueRow - HLSpace.xs, roomy.density.valuePlot)
        assertTrue(fit(834, values = 8).density.valueRow < fit(834, values = 2).density.valueRow)
    }

    @Test
    fun `held across the rows tighten first, then name and value share a line, and only then it scrolls`() {
        val tight = fit(381, lanes = listOf(3, 1))
        assertFalse(tight.scrolls || tight.density.oneLineNames)
        assertEquals(TimelineDensity.short.laneRow, tight.density.laneRow)
        val oneLine = fit(381, lanes = listOf(4, 1, 1), values = 8)
        assertTrue(!oneLine.scrolls && oneLine.density.oneLineNames && oneLine.density.valueRow >= TimelineFullChartLayout.minimumPlot)
        val scrolling = fit(381, lanes = listOf(6, 2, 2), values = 12)
        assertTrue(scrolling.scrolls && !scrolling.density.oneLineNames)
        assertEquals(lines.title + lines.value + HLSpace.xxs * 2, scrolling.density.valueRow)
    }

    @Test
    fun `names above their tracks keep a plot under each`() {
        val layout = fit(812, TimelineLayoutStyle.stacked, listOf(2, 1), 3)
        assertTrue(!layout.scrolls && layout.density.stackedPlot >= TimelineMetrics.valuePlotHeight)
        val crowded = fit(812, TimelineLayoutStyle.stacked, listOf(5, 2, 2, 1), 12)
        assertTrue(crowded.scrolls)
        assertEquals(TimelineFullChartLayout.minimumPlot, crowded.density.stackedPlot)
    }

    @Test
    fun `larger text scrolls sooner, and fitted rows do not grow a second time`() {
        val large = fit(500, lanes = listOf(4, 1), values = 7)
        val huge = fit(500, TimelineLayoutStyle.stacked, listOf(4, 1), 7, DynamicTypeSize.accessibility3, TimelineFullChartLayout.TextLines(34.dp, 28.dp))
        assertTrue(!large.scrolls && huge.scrolls && huge.density.laneRow > large.density.laneRow)
        assertEquals(huge.density, huge.density.scaled(DynamicTypeSize.accessibility3))
    }

    @Test
    fun `only lanes or only lines fit as well`() {
        assertFalse(fit(600, lanes = listOf(2, 1), values = 0).scrolls)
        val values = fit(600, lanes = emptyList(), values = 3)
        assertFalse(values.scrolls)
        assertEquals(192.dp, values.density.valueRow)
    }

    @Test
    fun `the page keeps its card and its insets`() {
        assertTrue(regular.card && !TimelineDensity.short.card)
        assertEquals(HLLayout.cardInset, TimelineBoardView.boardColumns(800.dp, regular).inset)
        assertEquals(0.dp, TimelineBoardView.boardColumns(800.dp, TimelineDensity.short).inset)
    }

    @Test
    fun `the floating controls hide at every height, never with TalkBack, large text or without a board`() {
        assertTrue(TimelineChromeState.autoHidesFullChart(showsBoard = true, assistiveTechnology = false, accessibilityTextSize = false))
        assertFalse(TimelineChromeState.autoHidesFullChart(showsBoard = false, assistiveTechnology = false, accessibilityTextSize = false))
        assertFalse(TimelineChromeState.autoHidesFullChart(showsBoard = true, assistiveTechnology = true, accessibilityTextSize = false))
        assertFalse(TimelineChromeState.autoHidesFullChart(showsBoard = true, assistiveTechnology = false, accessibilityTextSize = true))
    }

    @Test
    fun `a touch on a floating control is not the page`() {
        val controls = listOf(Rect(16f, 8f, 60f, 52f), Rect(40f, 780f, 360f, 824f))
        assertFalse(TimelineChromeState.isOnPage(Offset(30f, 30f), controls) || TimelineChromeState.isOnPage(Offset(200f, 800f), controls))
        assertTrue(TimelineChromeState.isOnPage(Offset(200f, 30f), controls) && TimelineChromeState.isOnPage(Offset(30f, 30f), emptyList()))
    }

    @Test
    fun `where the period stands, when it is named, and the row the controls keep`() {
        assertEquals(listOf(false, false, true, true), listOf(402, 466, 669, 874).map { TimelineFullChart.periodOnTop(it.dp) })
        assertTrue(TimelineFullChart.namesChosenPeriod(picked = true, controlsHidden = false, voiceOver = false))
        assertFalse(TimelineFullChart.namesChosenPeriod(picked = true, controlsHidden = true, voiceOver = false))
        assertFalse(TimelineFullChart.namesChosenPeriod(picked = false, controlsHidden = false, voiceOver = false))
        assertTrue(TimelineFullChart.namesChosenPeriod(picked = false, controlsHidden = true, voiceOver = true))
        assertTrue(TimelineFullChart.topReserve >= HLLayout.iconButton + HLSpace.sm)
    }

    @Test
    fun `the full screen and the page under it have their own names for a test`() {
        assertEquals("timeline.choices" to "timeline.across.choices", TimelinePage.choicesIdentifier(false) to TimelinePage.choicesIdentifier(true))
        assertNotEquals(TimelinePage.fullChartIdentifier(false), TimelinePage.fullChartIdentifier(true))
    }

    @Test
    fun `a pull down closes from far enough or with a flick`() {
        assertTrue(TimelineDownwardPan.closes(120.dp, 0.dp) && TimelineDownwardPan.closes(40.dp, 900.dp))
        assertFalse(TimelineDownwardPan.closes(80.dp, 300.dp) || TimelineDownwardPan.closes(10.dp, 2000.dp))
        assertEquals(50f to 0f, TimelineFullChart.pullOffset(100f) to TimelineFullChart.pullOffset(-30f))
    }

    @Test
    fun `TalkBack steps from stretch to stretch, never out of the window or past today`() {
        val window = TimelineWindow(from = 1000, to = 1090)
        fun step(forward: Boolean, from: Int, today: Int) = TimelineSummaryCard.step(forward, from, TimelineBucket.week, window, today)
        assertEquals(TimelineDay.bucketAfter(1001, TimelineBucket.week), step(true, 1001, 1080))
        assertEquals(1000, step(false, 1001, 1080))
        assertEquals(1078, step(true, 1078, 1078))
    }
}
