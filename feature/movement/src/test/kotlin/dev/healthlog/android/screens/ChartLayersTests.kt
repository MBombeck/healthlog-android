package dev.healthlog.android.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.screens.nutrition.NutrientDetailChart
import dev.healthlog.android.screens.nutrition.NutrientDetailSeries
import dev.healthlog.android.screens.nutrition.NutrientTargetPresentation
import dev.healthlog.android.screens.workouts.HRChart
import dev.healthlog.android.services.WorkoutHRSample
import dev.healthlog.android.stores.WorkoutHRCurve
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What lies over what in a chart, as `HLChartReferenceLines.swift` says it: a line under the measured values, its words over everything. */
class ChartLayersTests(private val variant: CaptureVariant) : MovementCapture(variant) {
    private var changed by mutableStateOf(false)
    private var series = 0
    private val midnight = Instant.parse("2026-11-29T23:00:00Z")

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    @Test
    fun `the line of the target runs under the bars`() {
        val days = (6 downTo 0).map { back -> midnight.minus(back.toLong(), ChronoUnit.DAYS).let { NutrientDetailSeries.Day("$back", it, it.plus(12, ChronoUnit.HOURS), 100.0) } }
        drive({ Chart { NutrientDetailChart(days, "mg", if (changed) NutrientTargetPresentation.ChartLine(lower = 50.0, upper = null) else null, 200.dp, open = null) } }) {
            val bars = seriesPixels { true }
            assertTrue(bars > 0)
            runOnIdle { changed = true }
            assertEquals(bars, seriesPixels { true })
        }
    }

    @Test
    fun `the mean of the heart rate is read before the curve`() {
        // The curve ends just over the mean, where its figure stands.
        val samples = (0..60).map { WorkoutHRSample(midnight.plusSeconds(it * 30L), if (it == 0) 120.0 else 130.0) }
        drive({ Chart { HRChart(WorkoutHRCurve("run", samples), avg = if (changed) 120.0 else null, max = null) } }) {
            val end = seriesPixels { it > 0.95 }
            assertTrue(end > 0)
            runOnIdle { changed = true }
            assertEquals(0, seriesPixels { it > 0.95 && it < 0.985 })
        }
    }

    @Composable
    private fun Chart(content: @Composable () -> Unit) {
        series = HLChartTints.series.toArgb()
        Box(Modifier.fillMaxWidth().testTag("chart")) { content() }
    }

    /** How much of the series is seen, in the part of the width that [within] names. */
    private fun ComposeContentTestRule.seriesPixels(within: (Double) -> Boolean): Int {
        settle()
        val map = onNodeWithTag("chart").captureToImage().toPixelMap()
        return (0 until map.width).filter { within(it.toDouble() / map.width) }.sumOf { x -> (0 until map.height).count { y -> map[x, y].toArgb() == series } }
    }
}
