package dev.healthlog.android.screens

import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.designsystem.HLDateFormat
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
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blood pressure page in its states and periods. */
class InsightsMetricScreenCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var state: InsightsMetricScreenState

    private fun page(
        name: String,
        world: BloodPressureWorld = BloodPressureWorld(),
        range: ChartDetailRange = ChartDetailRange.month,
        settled: String = "insights.metric.statusCard.bloodPressure",
        before: ComposeContentTestRule.() -> Unit = {},
    ): CapturedScreen {
        val container = world.container()
        // The app has asked who is signed in long before this page opens.
        runBlocking { container.moduleGate.load() }
        world.requests.clear()
        val store = container.makeChartDetailStore(MetricKind.bloodPressure).apply { this.range = range }
        return capture(
            name,
            before = {
                waitFor(settled)
                // The averages by time of day come with a request of their own.
                settle { !store.isLoading && onAllNodes(hasTestTag("insights.bpTimeOfDay.loading"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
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
        val world = BloodPressureWorld()
        val screen = page("insights-metric-bloodPressure", world)
        assertTrue(screen.texts.any { "120/75" in it.text })
        assertEquals("each once, and what iOS asks", recorded(), world.requests.map(::sortedQuery).sorted())
    }

    /**
     * What the iOS code asks for the same page, recorded by tools/requests. The mornings alone are asked for once
     * somebody chooses them, and the assessment only by what loads ahead: since iOS 1.8.0 no page of a metric shows it.
     * The notices of a device under the chart (`DeviceEventsBlock`) are younger than the recording.
     */
    private fun recorded(): List<String> {
        val recording = Json.parseToJsonElement(File("../../data/src/test/resources/requests/bloodPressure.chart.json").readText()).jsonObject
        return recording.getValue("exchanges").jsonArray.map { it.jsonObject }.map { exchange ->
            val query = exchange.getValue("query").jsonArray.joinToString("&") { pair -> pair.jsonArray.joinToString("=") { it.jsonPrimitive.content } }
            sortedQuery(exchange.getValue("path").jsonPrimitive.content + "?" + query)
        }.filter { "partOfDay" !in it && "blood-pressure-status" !in it }.plus("/api/insights/rhythm-events").sorted()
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

    /** Chosen on the page. The chart ends on the scales of the week, and as nothing happened in it there is no rail. */
    @Test fun week() {
        val screen = page("insights-metric-bloodPressure-week") {
            showChart()
            val segment = onAllNodes(hasContentDescription(ChartDetailRange.week.rangeAccessibilityLabel) and hasClickAction())
            // At the largest type the control is a menu.
            if (segment.fetchSemanticsNodes().isEmpty()) runOnUiThread { state.store.range = ChartDetailRange.week } else segment[0].performTouchInput { click() }
            settle { state.store.range == ChartDetailRange.week && state.store.series?.points?.size == 7 && !state.store.isLoading }
            show("insights.metric.advanced")
        }
        assertTrue(screen.elements.none { it.id == "chart.context.rail" })
        // Every second day from the first of the week, none near an edge: HLChartDateAxis.swift gives the same two. The largest type keeps every other label.
        fun label(day: Int) = HLDateFormat.dayMonth(Instant.parse("2026-11-${day}T12:00:00Z"))
        val shown = (24..30).filter { day -> screen.texts.any { it.text == label(day) } }
        assertEquals(if (variant == CaptureVariant.germanLargestFont) listOf(26) else listOf(26, 28), shown)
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

    private fun sortedQuery(request: String): String {
        val (path, query) = request.split("?", limit = 2) + ""
        if (query.isEmpty()) return path
        return path + "?" + query.split("&").map { if (it.startsWith("locale=")) "locale" else it }.sorted().joinToString("&")
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
