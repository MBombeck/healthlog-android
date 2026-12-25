package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.MeasurementsWorld.State
import dev.healthlog.android.screens.custommetrics.CustomMetricEditorSheet
import dev.healthlog.android.screens.custommetrics.CustomMetricEntrySheet
import dev.healthlog.android.screens.insights.InsightsMetricRoutes
import dev.healthlog.android.screens.insights.InsightsMetricScreen
import dev.healthlog.android.screens.insights.InsightsMetricScreenState
import dev.healthlog.android.screens.insights.InsightsMetricServices
import dev.healthlog.android.screens.measure.MeasureSheetState
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.screens.measure.stayForSecondReading
import dev.healthlog.android.screens.measurements.EditMeasurementSheet
import dev.healthlog.android.screens.measurements.MeasurementListModel
import dev.healthlog.android.screens.measurements.MeasurementListRoutes
import dev.healthlog.android.screens.measurements.MeasurementListScreen
import dev.healthlog.android.screens.measurements.MeasurementsDestinations
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CustomMetricRoute
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.stores.MeasurementListRoute
import dev.healthlog.android.stores.MeasurementsRoute
import dev.healthlog.android.stores.customMetricsStore
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The lists of the readings, the forms that log and correct them, and the metrics of a person's own, in every state. */
class MeasurementsCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val path: SnapshotStateList<Any> = mutableListOf<Any>().toMutableStateList()
    private val logged = mutableListOf<MetricKind?>()

    /** A page on its stack, opened over the same function the app uses. */
    private fun page(name: String, route: Any, state: State = State.many, settled: String?, before: ComposeContentTestRule.() -> Unit = {}): CapturedScreen {
        return page(name, route, MeasurementsWorld(state), settled, before)
    }

    private fun page(name: String, route: Any, world: MeasurementsWorld, settled: String?, before: ComposeContentTestRule.() -> Unit = {}): CapturedScreen {
        val container = world.container
        return capture(name, before = {
            settled?.let { waitFor(it) }
            before()
        }) {
            NavigationStack(path, root = { MeasurementsDestinations(route, container, path) { logged += it } }) { MeasurementsDestinations(it, container, path) { kind -> logged += kind } }
        }
    }

    private fun ComposeContentTestRule.waitFor(tag: String) {
        try {
            waitUntil(TIMEOUT) {
                waitForIdle()
                onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("no $tag, but " + onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }, timeout)
        }
        waitForIdle()
    }

    private fun ComposeContentTestRule.tap(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performClick()
        waitForIdle()
    }

    // MARK: - Which kinds there are, and the latest of all

    @Test fun picker() {
        page("measurements-picker", MeasurementsRoute.picker, settled = "measurements.picker.row.weight")
    }

    @Test fun pickerEmpty() {
        page("measurements-picker-empty", MeasurementsRoute.picker, State.none, "measurements.picker.empty") { tap("measurements.picker.empty.log") }
        assertEquals(listOf<MetricKind?>(null), logged)
    }

    @Test fun pickerFailed() {
        page("measurements-picker-failed", MeasurementsRoute.picker, State.refused, "measurements.picker.customMetrics")
    }

    @Test fun recent() {
        page("measurements-recent", MeasurementsRoute.picker, settled = "measurements.picker.row.weight") { chooseRecent() }
    }

    private fun ComposeContentTestRule.chooseRecent() {
        val segment = onAllNodes(hasText(localized("Recent")))
        if (segment.fetchSemanticsNodes().isEmpty()) {
            // At the largest type the control is a menu.
            tap("measurements.picker.modeSwitch")
        }
        onAllNodes(hasText(localized("Recent")))[0].performClick()
        waitFor("measurements.chrono.strip")
    }

    // MARK: - Every reading of one kind

    @Test fun weightList() {
        page("measurements-list", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search")
    }

    @Test fun pressureList() {
        page("measurements-list-bp", MeasurementListRoute(MetricKind.bloodPressure), settled = "measurements.list.search")
    }

    @Test fun listSelecting() {
        page("measurements-list-select", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search") { tap("measurements.list.select") }
    }

    @Test fun listEmpty() {
        page("measurements-list-empty", MeasurementListRoute(MetricKind.bloodPressure), State.none, "measurements.list.empty")
    }

    /** Where Health Connect is there, the readings of a cuff can come through it. */
    @Test fun listEmptyWithHealthConnect() {
        val container = MeasurementsWorld(State.none).container
        val model = MeasurementListModel(MetricKind.bloodPressure, container.measurementsRepo, container.measurementsStore, units = { UnitPreferences.standard })
        capture("measurements-list-empty-health", before = { waitFor("measurements.list.empty.vendorApp") }) {
            MeasurementListScreen(model, UnitPreferences.standard, MeasurementListRoutes({}, {}, openHealthAccess = {}))
        }
    }

    @Test fun listFailed() {
        page("measurements-list-failed", MeasurementListRoute(MetricKind.weight), State.refused, "hl.errorBanner")
    }

    /** What was read before is there at once. */
    @Test fun listOffline() {
        val world = MeasurementsWorld()
        runBlocking { world.container.measurementsRepo.recent(MetricKind.weight, limit = 400) }
        world.goOffline()
        page("measurements-list-offline", MeasurementListRoute(MetricKind.weight), world, "measurements.list.search")
    }

    @Test fun listNoMatches() {
        page("measurements-list-no-matches", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search") {
            onNodeWithTag("measurements.list.search", useUnmergedTree = true).performTextInput("zzz")
            mainClock.advanceTimeBy(400)
            waitForIdle()
        }
    }

    @Test fun listFilters() {
        page("measurements-list-filters", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search") {
            tap("measurements.list.valueRange.toggle")
            onNodeWithTag("measurements.list.valueRange.min", useUnmergedTree = true).performTextInput("80")
            onNodeWithTag("measurements.list.valueRange.max", useUnmergedTree = true).performTextInput("7,,")
            tap("measurements.list.dateRange.toggle")
            tap("measurements.list.dateRange.from")
            waitFor("measurements.list.dateRange.clear")
        }
    }

    /** Older weeks and months are one row each, and a locked reading says why on a tap. */
    @Test fun listBelow() {
        page("measurements-list-below", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search") {
            onAllNodes(hasTestTag("measurement.background"))[0].performClick()
            waitForIdle()
            onAllNodes(hasScrollAction()).onLast().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.3f, durationMillis = 800) }
            waitForIdle()
        }
    }

    /** Under a full page stands the way to the next one. */
    @Test fun listMore() {
        page("measurements-list-more", MeasurementListRoute(MetricKind.weight), MeasurementsWorld(isLong = true), "measurements.list.search") {
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag("measurements.list.loadMore"))
        }
    }

    @Test fun ownMetricValuesMore() {
        page("custom-metric-values-more", CustomMetricRoute("grip", showsAllValues = true), MeasurementsWorld(isLong = true), "customMetric.values.row.e0") {
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag("customMetric.values.loadMore"))
        }
    }

    @Test fun recentEmpty() {
        page("measurements-recent-empty", MeasurementsRoute.picker, State.none, "measurements.picker.empty") {
            if (onAllNodes(hasText(localized("Recent"))).fetchSemanticsNodes().isEmpty()) tap("measurements.picker.modeSwitch")
            onAllNodes(hasText(localized("Recent")))[0].performClick()
            waitFor("measurements.chrono.empty")
        }
    }

    // MARK: - The page of a metric

    /** The number on top says where it comes from on a tap, and the button still says the number. */
    @Test fun metricWeight() {
        val world = MeasurementsWorld()
        val screen = capture("insights-metric-weight", before = {
            waitFor("measurement.background")
            onNodeWithTag("measurement.background").performClick()
            waitFor("insights.metric.rangeDelta")
        }) { MetricPage(world.container, MetricKind.weight) }
        val card = screen.elements.first { it.id == "measurement.background" }
        assertTrue("the card says its number: ${card.label}", Regex("72[.,]4, kg").containsMatchIn(card.label.orEmpty()))
    }

    /** Every kind opens on the same page, one after the other, with readings and without. */
    @Test fun everyMetricOpens() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val container = MeasurementsWorld().container
        var kind by mutableStateOf(MetricKind.entries.first())
        drive({ key(kind) { MetricPage(container, kind) } }) {
            for (next in MetricKind.entries) {
                runOnIdle { kind = next }
                waitFor("BackButton")
                waitForIdle()
            }
        }
    }

    @Composable
    private fun MetricPage(container: AppContainer, kind: MetricKind) {
        val state = remember { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) }
        InsightsMetricScreen(state, InsightsMetricRoutes(onBack = {}, openMeasurements = {}, openRecord = { {} }))
    }

    // MARK: - The form that logs

    private fun measure(
        name: String,
        kind: MetricKind,
        units: UnitPreferences = UnitPreferences.standard,
        write: Int = 200,
        fill: MeasureSheetState.() -> Unit = {},
        before: ComposeContentTestRule.() -> Unit = {},
    ): MeasureSheetState {
        // The form takes its time when it is made.
        HLClock.hold(MOMENT, ZONE)
        val world = MeasurementsWorld().apply { writeStatus = write }
        val container = world.container
        val state = MeasureSheetState(container.measurementsStore, units, weekService = null, container.defaults, kind)
        runBlocking { container.measurementsStore.load() }
        capture(name, before = before) {
            remember { state.fill() }
            Sheet(true, {}) { MeasureSheetView(state) }
        }
        return state
    }

    @Test fun measurePressure() {
        measure("measure-bp", MetricKind.bloodPressure)
    }

    @Test fun measurePressureTurned() {
        measure("measure-bp-turned", MetricKind.bloodPressure, fill = { systolic = "80"; diastolic = "120" })
    }

    @Test fun measureGlucose() {
        measure("measure-glucose", MetricKind.glucose, UnitPreferences.standard.copy(glucose = GlucoseUnit.mmolL), fill = { scalar = "5,5" })
    }

    @Test fun measurePain() {
        measure("measure-pain", MetricKind.painNRS, fill = { painScore = 3 })
    }

    @Test fun measureFarFromTheLast() {
        measure("measure-weight-far", MetricKind.weight, fill = { scalar = "8" })
    }

    @Test fun measureOutOfRange() {
        val state = measure("measure-weight-range", MetricKind.weight, fill = { scalar = "99999" })
        assertTrue(!state.canSave)
    }

    @Test fun measureRefused() {
        val state = measure("measure-refused", MetricKind.weight, write = 422, fill = { scalar = "72" }) {
            onNodeWithTag("measure-sheet.save-and-next").performScrollTo().performClick()
            waitFor("measure-sheet.save-error.banner")
        }
        assertEquals("72", state.scalar)
    }

    /** Saved and on to the next: the way back lies in the sheet, the last value of the new kind under its field. */
    @Test fun measureAndNext() {
        measure("measure-next", MetricKind.weight, fill = { scalar = "72" }) {
            onNodeWithTag("measure-sheet.save-and-next").performScrollTo().performClick()
            waitFor("measure-sheet.receipt")
        }
    }

    @Test fun measureSecondReading() {
        measure("measure-second-reading", MetricKind.bloodPressure, fill = {
            stayForSecondReading(BloodPressureWeek.NextStep(BloodPressureWeek.Part.morning, after = MOMENT, until = MOMENT.plusSeconds(1800)))
        })
    }

    // MARK: - The form that corrects

    private fun edit(name: String, measurement: Measurement, units: UnitPreferences = UnitPreferences.standard) {
        val container = MeasurementsWorld().container
        capture(name) { Sheet(true, {}) { EditMeasurementSheet(measurement, container.measurementsRepo, units) {} } }
    }

    private val morning = Instant.parse("2026-11-29T06:20:00Z")

    @Test fun editPressure() = edit("measurement-edit-bp", Measurement("sys-1", MetricKind.bloodPressure, morning, MeasurementValue.BloodPressure(121.0, 78.0), "nach dem Aufstehen", bloodPressureDiastolicId = "dia-1"))

    @Test fun editWeight() = edit("measurement-edit-weight", Measurement("w1", MetricKind.weight, morning, MeasurementValue.Scalar(72.62)), UnitPreferences.standard.copy(weight = WeightUnit.lb))

    @Test fun editGlucose() = edit("measurement-edit-glucose", Measurement("g1", MetricKind.glucose, morning, MeasurementValue.Scalar(97.0), glucoseContext = GlucoseContext.fasting))

    // MARK: - The metrics of a person's own

    @Test fun ownMetrics() {
        page("custom-metrics", MeasurementsRoute.customMetrics, settled = "customMetrics.row.grip")
    }

    @Test fun ownMetricsEmpty() {
        page("custom-metrics-empty", MeasurementsRoute.customMetrics, State.none, "customMetrics.empty")
    }

    @Test fun ownMetricsFailed() {
        page("custom-metrics-failed", MeasurementsRoute.customMetrics, State.refused, settled = null) { waitFor("async.list.error.retry") }
    }

    @Test fun ownMetric() {
        page("custom-metric-detail", CustomMetricRoute("grip"), settled = "customMetric.detail.latest")
    }

    @Test fun ownMetricBelow() {
        page("custom-metric-detail-below", CustomMetricRoute("grip"), settled = "customMetric.detail.latest") { onNodeWithTag("customMetric.detail.allValues", useUnmergedTree = true).performScrollTo() }
    }

    @Test fun ownMetricFullscreen() {
        page("custom-metric-fullscreen", CustomMetricRoute("grip"), settled = "customMetric.detail.latest") {
            onNodeWithTag("chart.card").performScrollTo().performTouchInput { click(Offset(centerX, 60f)) }
            waitFor("chartDetail.fullscreen.dismiss")
        }
    }

    @Test fun ownMetricValues() {
        page("custom-metric-values", CustomMetricRoute("grip", showsAllValues = true), settled = "customMetric.values.row.e0")
    }

    @Test fun ownMetricValuesEmpty() {
        page("custom-metric-values-empty", CustomMetricRoute("empty", showsAllValues = true), settled = "customMetric.values.empty")
    }

    private fun ownSheet(name: String, content: @Composable (CustomMetricsStore) -> Unit) {
        val store = MeasurementsWorld().container.customMetricsStore
        runBlocking {
            store.load()
            store.loadEntries("grip")
        }
        capture(name) { Sheet(true, {}) { content(store) } }
    }

    @Test fun ownMetricEditor() = ownSheet("custom-metric-editor") { CustomMetricEditorSheet(it, existing = it.metric("grip")) }

    @Test fun ownMetricNew() = ownSheet("custom-metric-new") { CustomMetricEditorSheet(it, existing = null) }

    @Test fun ownMetricEntry() = ownSheet("custom-metric-entry") { CustomMetricEntrySheet(it, it.metric("grip")!!, existing = it.entries("grip")[1]) }

    // MARK: - The way through the pages

    @Test fun waysThroughThePages() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val container = MeasurementsWorld().container
        drive({
            NavigationStack(path, root = { MeasurementsDestinations(MeasurementsRoute.picker, container, path) { logged += it } }) { MeasurementsDestinations(it, container, path) { kind -> logged += kind } }
        }) {
            waitFor("measurements.picker.row.weight")
            tap("measurements.picker.row.weight")
            waitFor("measurements.list.search")
            assertEquals(listOf<Any>(MeasurementListRoute(MetricKind.weight)), path.toList())
            runOnIdle { path.clear() }
            waitFor("measurements.picker.row.weight")
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag("measurements.picker.customMetrics"))
            tap("measurements.picker.customMetrics")
            waitFor("customMetrics.row.grip")
            tap("customMetrics.row.grip")
            waitFor("customMetric.detail.allValues")
            onNodeWithTag("customMetric.detail.allValues", useUnmergedTree = true).performScrollTo()
            tap("customMetric.detail.allValues")
            waitFor("customMetric.values.row.e0")
            assertEquals(CustomMetricRoute("grip", showsAllValues = true), path.last())
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
