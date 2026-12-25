package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.SleepNightFixture.segment
import dev.healthlog.android.screens.insights.SleepNightFixture.session
import dev.healthlog.android.screens.insights.sub.SleepHypnogramAX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a screen reader says of a night. */
class SleepHypnogramAXTests : ScreensTest() {
    @Test
    fun `the stretches are read in the order of the night`() {
        val ordered = SleepHypnogramAX.orderedSegments(SleepNightFixture.overlapping)
        assertEquals(listOf(SleepStage.core, SleepStage.deep), ordered.map { it.stage })
        assertEquals(SleepNightFixture.overlapping.start, ordered[0].start)
        assertEquals(SleepNightFixture.overlapping.end, ordered[1].end)
    }

    @Test
    fun `each stretch is one point with its stage and its times`() {
        val chart = SleepHypnogramAX.descriptor(session(segment(SleepStage.core, 0, 90), segment(SleepStage.deep, 90, 150), segment(SleepStage.rem, 150, 200)))
        val series = chart.series.single()
        assertEquals(3, series.dataPoints.size)
        assertFalse(series.isContinuous)
        assertTrue(!chart.title.isNullOrEmpty() && !chart.summary.isNullOrEmpty())
        val first = chart.xAxis.valueDescriptionProvider(45 * 60.0)
        assertTrue(first, "23:00" in first && "00:30" in first)
        assertEquals("23:30", chart.xAxis.valueDescriptionProvider(30 * 60.0))
        assertEquals("", chart.xAxis.valueDescriptionProvider(Double.NaN))
        val stages = checkNotNull(chart.yAxis)
        assertTrue(stages.valueDescriptionProvider(SleepStage.deep.depthRank.toDouble()).isNotEmpty())
        assertEquals("", stages.valueDescriptionProvider(99.0))
    }

    @Test
    fun `a night without stretches is still introduced`() {
        val chart = SleepHypnogramAX.descriptor(session())
        assertTrue(chart.series.single().dataPoints.isEmpty())
        assertFalse(chart.summary.isNullOrEmpty())
    }
}
