package dev.healthlog.android.screens

import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.InsightsMetricRoutes
import dev.healthlog.android.screens.insights.InsightsMetricScreen
import dev.healthlog.android.screens.insights.InsightsMetricScreenState
import dev.healthlog.android.screens.insights.InsightsMetricServices
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.choosePartOfDay
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blood pressure page in its states and periods. */
class InsightsMetricScreenCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var state: InsightsMetricScreenState

    private fun page(
        name: String,
        world: BloodPressureWorld = BloodPressureWorld(),
        range: ChartDetailRange = ChartDetailRange.month,
        settled: String = "insights.metric.statusCard.bloodPressure",
        before: ComposeContentTestRule.() -> Unit = {},
    ): CapturedScreen {
        val container = world.container()
        val store = container.makeChartDetailStore(MetricKind.bloodPressure).apply { this.range = range }
        return capture(
            name,
            before = {
                waitFor(settled)
                settle { !store.isLoading }
                before()
            },
        ) {
            state = remember { InsightsMetricScreenState(MetricKind.bloodPressure, store, InsightsMetricServices(container)) }
            InsightsMetricScreen(state, InsightsMetricRoutes(onBack = {}, openMeasurements = {}, openRecord = { {} }))
        }
    }

    private fun ComposeContentTestRule.waitFor(tag: String) =
        waitUntil(TIMEOUT) { onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** Looks after the main thread has done its work: the stores run on it. */
    private fun ComposeContentTestRule.settle(condition: () -> Boolean) {
        waitUntil(TIMEOUT) {
            waitForIdle()
            condition()
        }
        waitForIdle()
    }

    private fun ComposeContentTestRule.show(tag: String) {
        waitFor(tag)
        // The forms a ViewThatFits did not choose are in the tree as well.
        onAllNodes(hasTestTag(tag), useUnmergedTree = true)[0].performScrollTo()
        waitForIdle()
    }

    private fun ComposeContentTestRule.showChart() {
        waitFor("chart.context.rail")
        show("insights.metric.advanced")
    }

    @Test fun top() {
        val screen = page("insights-metric-bloodPressure")
        assertTrue(screen.texts.any { "120/75" in it.text })
    }

    @Test fun chart() {
        page("insights-metric-bloodPressure-chart") { showChart() }
    }

    @Test fun belowTheChart() {
        page("insights-metric-bloodPressure-below") { show("insights.correlations.disclaimer") }
    }

    @Test fun day() {
        page("insights-metric-bloodPressure-day", range = ChartDetailRange.day) { show("chart.card") }
    }

    @Test fun week() {
        page("insights-metric-bloodPressure-week", range = ChartDetailRange.week) { showChart() }
    }

    @Test fun sixMonths() {
        page("insights-metric-bloodPressure-sixMonths", range = ChartDetailRange.sixMonths) { showChart() }
    }

    @Test fun all() {
        page("insights-metric-bloodPressure-all", range = ChartDetailRange.all) { showChart() }
    }

    /** A finger on the plot, still down: the line, both points and the callout at the nearest reading. */
    @Test fun scrub() {
        page("insights-metric-bloodPressure-scrub") {
            showChart()
            onNodeWithTag("chart.card").performTouchInput {
                down(Offset(width * 0.4f, height * 0.5f))
                moveBy(Offset(viewConfiguration.touchSlop + 20f, 0f))
                moveBy(Offset(40f, 0f))
            }
            waitForIdle()
            assertNotNull(state.selectedDate)
        }
        assertEquals(false, state.presentFullscreenChart)
    }

    /** A mark under the chart opens what happened there. */
    @Test fun context() {
        page("insights-metric-bloodPressure-context") {
            showChart()
            onAllNodes(hasTestTag("chart.context.mark"), useUnmergedTree = true)[0].performTouchInput { click() }
            waitFor("chart.context.detail")
            show("insights.metric.advanced")
        }
    }

    /** The chart of the mornings alone. */
    @Test fun partOfDay() {
        page("insights-metric-bloodPressure-morning") {
            showChart()
            onNodeWithTag("insights.metric.advanced").performTouchInput { click() }
            waitForIdle()
            runOnUiThread { state.store.choosePartOfDay(BloodPressureTimeOfDay.Part.morning) }
            waitFor("chart.card.caption")
            settle { state.store.partOfDayChart.series != null }
            show("insights.metric.advanced")
        }
    }

    /** A tap on the card opens the chart alone. */
    @Test fun fullscreen() {
        page("insights-metric-bloodPressure-fullscreen") {
            showChart()
            onNodeWithTag("chart.card").performTouchInput { click(Offset(width * 0.5f, height * 0.1f)) }
            waitFor("chartDetail.fullscreen.dismiss")
            onNodeWithTag("chartDetail.fullscreen.dismiss").assertIsDisplayed()
        }
        assertTrue(state.presentFullscreenChart)
    }

    @Test fun oneReading() {
        page("insights-metric-bloodPressure-one", BloodPressureWorld(BloodPressureWorld.Readings.one), settled = "insights.bpTimeOfDay")
    }

    @Test fun noReading() {
        page("insights-metric-bloodPressure-empty", BloodPressureWorld(BloodPressureWorld.Readings.none), settled = "insights.bpTimeOfDay.empty")
    }

    @Test fun unreachable() {
        page("insights-metric-bloodPressure-failed", BloodPressureWorld(BloodPressureWorld.Readings.unreachable), settled = "chart.card.failed")
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
