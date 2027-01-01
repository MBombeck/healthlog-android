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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import dev.healthlog.android.designsystem.HLTimeRange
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
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.MeasurementsWorld.State
import dev.healthlog.android.screens.custommetrics.CustomMetricEditorSheet
import dev.healthlog.android.screens.custommetrics.CustomMetricEntrySheet
import dev.healthlog.android.screens.custommetrics.CustomMetricEntryState
import dev.healthlog.android.screens.insights.InsightsMetricRoutes
import dev.healthlog.android.screens.insights.InsightsMetricScreen
import dev.healthlog.android.screens.insights.InsightsMetricScreenState
import dev.healthlog.android.screens.insights.InsightsMetricServices
import dev.healthlog.android.screens.measure.MeasureSheetState
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.screens.measure.stayForSecondReading
import dev.healthlog.android.screens.measurements.EditMeasurementSheet
import dev.healthlog.android.screens.measurements.EditMeasurementSheetState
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
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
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

    /** What a sleep apnea device and a phone sent stands under its name. */
    @Test fun pickerDevices() {
        val screen = page("measurements-picker-devices", MeasurementsRoute.picker, MeasurementsWorld(hasDevices = true), "measurements.picker.row.weight") {
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag("measurements.picker.row.papUsage"))
        }
        if (variant == CaptureVariant.germanLight) assertTrue("${screen.elements.map { it.label }}", screen.elements.any { "CPAP-Nutzung" in it.label.orEmpty() })
    }

    /** A night without a row is missing from the list and not a night of zero minutes. */
    @Test fun papList() {
        page("measurements-list-pap", MeasurementListRoute(MetricKind.papUsage), MeasurementsWorld(hasDevices = true), "measurements.list.search")
    }

    // MARK: - Every reading of one kind

    @Test fun weightList() {
        page("measurements-list", MeasurementListRoute(MetricKind.weight), settled = "measurements.list.search")
    }

    @Test fun pressureList() {
        page("measurements-list-bp", MeasurementListRoute(MetricKind.bloodPressure), settled = "measurements.list.search")
    }

    /** A day with a nap says the night and the nap apart, a day of naps alone says so. */
    @Test fun sleepList() {
        val screen = page("measurements-list-sleep", MeasurementListRoute(MetricKind.sleep), MeasurementsWorld().apply { hasNights = true }, "measurements.list.search")
        if (variant == CaptureVariant.germanLight) {
            val said = screen.elements.mapNotNull { it.label }
            assertTrue("$said", said.any { "Nacht 7 Std. 10 Min., Nickerchen 40 Min." in it } && said.any { "Nur Nickerchen" in it })
        }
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
            remember { state.apply(fill) }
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

    /** The day holds one value, and one is no course: the frame says so and keeps the bar. */
    @Test fun ownMetricFullscreenEmpty() {
        page("custom-metric-fullscreen-empty", CustomMetricRoute("grip"), settled = "customMetric.detail.latest") {
            onNodeWithTag("chart.card").performScrollTo().performTouchInput { click(Offset(centerX, 60f)) }
            waitFor("chartDetail.fullscreen.dismiss")
            fun period(of: HLTimeRange) = onAllNodes((hasContentDescription(of.rangeAccessibilityLabel) or hasText(of.rangeAccessibilityLabel)) and hasClickAction()).onLast()
            // At the largest type the control is a menu.
            if (variant == CaptureVariant.germanLargestFont) period(HLTimeRange.month).performClick()
            waitForIdle()
            period(HLTimeRange.day).performClick()
            waitFor("chart.fullscreen.empty")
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

    /** The first value there is logged elsewhere while the list is open: the next page then begins with a row that is here already. */
    @Test fun ownMetricValuesMoreAfterAnotherPhone() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val values = (0L until 520L).map { "v$it" to MOMENT.minusSeconds(3600 * (it + 1)) }
        val world = MeasurementsWorld().apply { ownValues = values }
        val container = world.container
        val route = CustomMetricRoute("grip", showsAllValues = true)
        drive({ NavigationStack(path, root = { MeasurementsDestinations(route, container, path) {} }) { MeasurementsDestinations(it, container, path) {} } }) {
            waitFor("customMetric.values.row.v0")
            world.ownValues = listOf("new" to MOMENT) + values
            fun list() = onAllNodes(hasScrollToNodeAction()).onLast()
            list().performScrollToNode(hasTestTag("customMetric.values.loadMore"))
            tap("customMetric.values.loadMore")
            waitUntil(TIMEOUT) {
                waitForIdle()
                container.customMetricsStore.entries("grip").size == 521
            }
            waitForIdle()
            list().performScrollToNode(hasTestTag("customMetric.values.row.v519"))
            list().performScrollToNode(hasTestTag("customMetric.values.row.new"))
        }
    }

    // MARK: - Whose time a form asks for

    private fun <T> withAccount(zone: String, body: () -> T): T {
        val before = ProfileTimeZoneBox.shared
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of(zone)) }
        try {
            return body()
        } finally {
            ProfileTimeZoneBox.shared = before
        }
    }

    private val wheels = SemanticsMatcher("a wheel") {
        it.config.getOrElseNullable(SemanticsProperties.ProgressBarRangeInfo) { null }?.let { range -> range != ProgressBarRangeInfo.Indeterminate } == true
    }

    /** Opens the wheels behind the time that reads [shown] and turns them. */
    private fun ComposeContentTestRule.turn(shown: String, hour: Int? = null, minute: Int? = null) {
        onNode(hasText(shown) and hasClickAction()).performScrollTo().performClick()
        waitForIdle()
        for ((index, value) in listOf(hour, minute).withIndex()) {
            if (value != null) onAllNodes(wheels)[index].performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
            waitForIdle()
        }
    }

    private class OpenForm(val content: @Composable () -> Unit, val chosen: () -> Instant, val choose: (Instant) -> Unit)

    /** The three forms, each at [at]; the last two correct what is stored at that time. */
    private fun forms(at: Instant): Map<String, () -> OpenForm> {
        val container = MeasurementsWorld().container
        val metric = CustomMetricDTO(id = "grip", name = "Griffkraft", unit = "kg")
        fun own(existing: CustomMetricEntryDTO?): OpenForm {
            val state = CustomMetricEntryState(container.customMetricsStore, metric, existing)
            return OpenForm({ Sheet(true, {}) { CustomMetricEntrySheet(state) } }, { state.measuredAt }, { state.measuredAt = it })
        }
        return mapOf(
            "log" to {
                val state = MeasureSheetState(container.measurementsStore, UnitPreferences.standard, weekService = null, container.defaults, MetricKind.weight)
                OpenForm({ Sheet(true, {}) { MeasureSheetView(state) } }, { state.recordedAt }, { state.recordedAt = it })
            },
            "own value" to { own(null) },
            "correct" to {
                val state = EditMeasurementSheetState(Measurement("w1", MetricKind.weight, at, MeasurementValue.Scalar(72.0)), UnitPreferences.standard)
                OpenForm({ Sheet(true, {}) { EditMeasurementSheet(state, container.measurementsRepo, UnitPreferences.standard) {} } }, { state.recordedAt }, { state.recordedAt = it })
            },
            "correct own value" to { own(CustomMetricEntryDTO("e1", "grip", 7.5, "kg", at.toString())) },
        )
    }

    private fun inEachForm(at: Instant, steps: ComposeContentTestRule.(name: String, form: OpenForm) -> Unit) {
        assumeTrue(variant == CaptureVariant.germanLight)
        HLClock.hold(MOMENT, ZONE)
        var open: OpenForm? by mutableStateOf(null)
        val forms = forms(at)
        drive({ open?.let { key(it) { it.content() } } }) {
            for ((name, make) in forms) {
                val form = make().apply { choose(at) }
                runOnIdle { open = form }
                waitForIdle()
                steps(name, form)
                runOnIdle { open = null }
                waitForIdle()
            }
        }
    }

    /** The zone of the profile changes while a form is open: neither the text nor what the wheels say moves with it. */
    @Test fun openFormsKeepTheirZone() = withAccount("Europe/Berlin") {
        inEachForm(Instant.parse("2026-11-29T08:30:00Z")) { name, form ->
            ProfileTimeZoneBox.shared.update(ZoneId.of("America/New_York"))
            turn("09:30", hour = 8)
            assertEquals(name, Instant.parse("2026-11-29T07:30:00Z"), form.chosen())
            onNode(hasText("08:30") and hasClickAction()).assertExists(name)
            onNodeWithTag("datePicker.zone", useUnmergedTree = true).assertDoesNotExist()
            ProfileTimeZoneBox.shared.update(ZoneId.of("Europe/Berlin"))
        }
    }

    /** The hour the clocks go through twice: a new entry is the first pass, a correction stays with the one it had. */
    @Test fun formsInTheDoubledHour() = withAccount("Europe/Berlin") {
        inEachForm(Instant.parse("2026-10-25T01:30:00Z")) { name, form ->
            turn("02:30", minute = 40)
            assertEquals(name, Instant.parse(if ("correct" in name) "2026-10-25T01:40:00Z" else "2026-10-25T00:40:00Z"), form.chosen())
        }
    }

    /** A phone away from the zone of the account: the form says whose time it asks for. */
    @Test fun measureAway() = withAccount("America/New_York") {
        measure("measure-weight-away", MetricKind.weight, fill = { scalar = "72" }) { onNodeWithTag("datePicker.zone", useUnmergedTree = true).performScrollTo() }
        Unit
    }

    /** The row and the chart name the same day: that of the account, where it is tomorrow already. */
    @Test fun ownMetricAway() = withAccount("Asia/Tokyo") {
        val screen = page("custom-metric-detail-away", CustomMetricRoute("grip"), settled = "customMetric.detail.latest") {
            onNodeWithTag("chart.card").performScrollTo().performTouchInput {
                down(Offset(width * 0.6f, height * 0.5f))
                moveBy(Offset(viewConfiguration.touchSlop + 20f, 0f))
                moveBy(Offset(width.toFloat(), 0f))
            }
            waitForIdle()
        }
        // Measured on the 29th at 18:00 in Berlin.
        if (variant == CaptureVariant.germanLight) assertTrue("${screen.texts.map { it.text }}", screen.texts.any { it.text == "30. Nov. 2026" })
    }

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
            settle()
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
