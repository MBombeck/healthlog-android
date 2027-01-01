package dev.healthlog.android.screens

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.models.imaging.ImagingPermissions
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.screens.RecordsWorld.State
import dev.healthlog.android.screens.imaging.ImagingDestinations
import dev.healthlog.android.screens.imaging.ImagingExamRoute
import dev.healthlog.android.screens.imaging.ImagingExamSheet
import dev.healthlog.android.screens.imaging.ImagingExamState
import dev.healthlog.android.screens.imaging.PickedFile
import dev.healthlog.android.screens.imaging.isImagingRoute
import dev.healthlog.android.screens.labs.AddLabResultSheet
import dev.healthlog.android.screens.labs.BiomarkerAliasesSheet
import dev.healthlog.android.screens.labs.BiomarkerEditorSheet
import dev.healthlog.android.screens.labs.BiomarkerMergeSheet
import dev.healthlog.android.screens.labs.BiomarkerUnitsSheet
import dev.healthlog.android.screens.labs.Chooser
import dev.healthlog.android.screens.labs.LabCatalogRoute
import dev.healthlog.android.screens.labs.LabMarkerRoute
import dev.healthlog.android.screens.labs.LabResultRoute
import dev.healthlog.android.screens.labs.LabScanSheet
import dev.healthlog.android.screens.labs.LabScanState
import dev.healthlog.android.screens.labs.LabsDestinations
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.imagingStore
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.util.concurrent.CountDownLatch
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The laboratory and the imaging exams in every state, opened over the functions the app uses. */
class RecordsCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val path: SnapshotStateList<Any> = mutableListOf<Any>().toMutableStateList()
    private val worlds = mutableListOf<RecordsWorld>()

    /** The phone of the captures has no camera by itself. */
    @Before
    fun camera() = shadowOf(ApplicationProvider.getApplicationContext<Context>().packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)

    @After
    fun closeWorlds() = worlds.forEach { it.close() }

    private fun world(state: State = State.many, change: RecordsWorld.() -> Unit = {}): RecordsWorld = RecordsWorld(state).also {
        worlds += it
        it.change()
    }

    @Composable
    private fun Destination(route: Any, container: AppContainer) {
        val open = { link: RelatedLink -> { openedAddresses += link.recordID } }
        if (isImagingRoute(route)) ImagingDestinations(route, container, path, open) else LabsDestinations(route, container, path, open)
    }

    private fun page(name: String, route: Any, world: RecordsWorld = world(), settled: String?, before: ComposeContentTestRule.() -> Unit = {}): CapturedScreen =
        capture(name, before = {
            settled?.let { waitFor(it) }
            before()
        }) { NavigationStack(path, root = { Destination(route, world.container) }) { Destination(it, world.container) } }

    /** A sheet over an empty page, closed by its own controls. */
    private fun sheet(name: String, settled: String, before: ComposeContentTestRule.() -> Unit = {}, content: @Composable () -> Unit): CapturedScreen =
        capture(name, before = {
            waitFor(settled)
            before()
        }) {
            var open by remember { mutableStateOf(true) }
            Sheet(open, { open = false }) { content() }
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
        onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.scrollTo(tag: String) {
        onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag(tag))
        waitForIdle()
    }

    private fun RecordsWorld.loaded(): RecordsWorld = apply { runBlocking { container.labsStore.load() } }
    private fun RecordsWorld.lab(id: String) = container.labsStore.labs.first { it.id == id }
    private fun RecordsWorld.marker(id: String) = container.labsStore.biomarkers.first { it.id == id }

    // MARK: - The list

    @Test fun labs() {
        page("labs", MoreRoute.labs, settled = "labs.byType.item") {
            waitFor("labs.clinicalSignals.changes")
        }
    }

    @Test fun labsClosesTheChanges() {
        page("labs-by-date", MoreRoute.labs, settled = "labs.clinicalSignals.changes") {
            tap("labs.clinicalSignals.dismiss")
            onAllNodesWithTag("labs.clinicalSignals.changes").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
            onNode(hasText(localized("labs.sort.chronological"))).performClick()
            waitFor("labs.chronological.item")
        }
    }

    @Test fun labsMenu() {
        page("labs-menu", MoreRoute.labs, settled = "labs.byType.item") {
            tap("labs.toolbar.more")
            waitFor("labs.menu.scan")
        }
    }

    @Test fun labsFolded() {
        page("labs-folded", MoreRoute.labs, world { hasLayout = true }, "labs.group.lipids")
    }

    @Test fun labsEmpty() {
        page("labs-empty", MoreRoute.labs, world(State.none), "labs.empty.add")
    }

    @Test fun labsLoading() {
        page("labs-loading", MoreRoute.labs, world(State.silent), settled = null)
    }

    @Test fun labsFailed() {
        page("labs-failed", MoreRoute.labs, world(State.refused), settled = null) { waitForText("async.list.error.title") }
    }

    @Test fun labsOffline() {
        val world = world().loaded()
        world.goOffline()
        page("labs-offline", MoreRoute.labs, world, "labs.byType.item")
    }

    @Test fun labsWithoutCatalogue() {
        page("labs-no-catalogue", MoreRoute.labs, world { hasCatalogue = false }, "labs.biomarkerCatalogErrorState")
    }

    @Test fun labsOff() {
        val world = world { instead["labs"] = 403 to """{"data":null,"error":"off","errorCode":"module.disabled"}""" }
        page("labs-off", MoreRoute.labs, world, settled = "labs.optIn.enable")
    }

    private fun ComposeContentTestRule.waitForText(key: String) {
        waitUntil(TIMEOUT) {
            waitForIdle()
            onAllNodes(hasText(localized(key)) or hasContentDescription(localized(key), substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // MARK: - A marker and a reading

    private fun ldl(world: RecordsWorld) = LabMarkerRoute("ldl", "LDL-Cholesterin", "ldl", world.loaded().lab("l1"))

    @Test fun marker() {
        val world = world()
        page("lab-marker", ldl(world), world, "biomarker.detail.latestValues")
    }

    @Test fun markerFurtherDown() {
        val world = world()
        page("lab-marker-below", ldl(world), world, "biomarker.detail.latestValues") {
            onNodeWithTag("biomarker.detail.showAll", useUnmergedTree = true).performScrollTo()
        }
    }

    @Test fun markerMenu() {
        val world = world()
        page("lab-marker-menu", ldl(world), world, "biomarker.detail.latestValues") { tap("biomarker.detail.gear") }
    }

    @Test fun markerInfo() {
        val world = world()
        page("lab-marker-info", ldl(world), world, "biomarker.detail.latestValues") { tap("biomarker.detail.info") }
    }

    @Test fun markerWithOneValue() {
        val world = world().loaded()
        page("lab-marker-single", LabMarkerRoute("name:inr", "INR", null, world.lab("i1")), world, "biomarker.detail.latestValues")
    }

    /** A number nobody can place: it is listed and no figure, chart or bar takes it. */
    @Test fun markerWithAnUnstatedUnit() {
        val world = world { hasUnstatedUnit = true }.loaded()
        page("lab-marker-unstated-unit", LabMarkerRoute("ldl", "LDL-Cholesterin", "ldl", world.lab("l0")), world, "biomarker.detail.latestValues") {
            val number = Regex("^5[.,]1$")
            fun shown(text: Regex) = onAllNodes(SemanticsMatcher("$text") { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text.matches(it.text) } }, useUnmergedTree = true)
                .fetchSemanticsNodes().size
            assertEquals("large at the top and not as the least", 1, shown(number))
            assertEquals("in the list, with what it lacks", 1, shown(Regex("^5[.,]1 ${Regex.escape(localized("labs.unit.missing"))}$")))
        }
    }

    /** The same marker with and without such a number: what is drawn and worked out stays the same. */
    @Test fun aNumberWithoutAUnitChangesNoChartAndNoFigure() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val stated = world().loaded()
        val unstated = world { hasUnstatedUnit = true }.loaded()
        var shown by mutableStateOf(stated to "l1")
        drive({
            key(shown) { NavigationStack(path, root = { Destination(LabMarkerRoute("ldl", "LDL-Cholesterin", "ldl", shown.first.lab(shown.second)), shown.first.container) }) {} }
        }) {
            fun said(what: Regex): List<String> = onAllNodes(SemanticsMatcher("$what") { node -> node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any(what::containsMatchIn) })
                .fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.ContentDescription] }
            fun page(): Pair<List<String>, IntArray> {
                waitFor("chart.card")
                settle()
                val figures = said(Regex("^(Min|Mean|Max|Median) "))
                // Away from the bar that floats over the lower edge, and to the same height on both pages.
                val above = onNodeWithTag("chart.card").fetchSemanticsNode().boundsInRoot.top - 400
                onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, above) }
                settle()
                assertEquals(400f, onNodeWithTag("chart.card").fetchSemanticsNode().boundsInRoot.top, 1f)
                return figures to onNodeWithTag("chart.card").captureToImage().toPixelMap().buffer
            }
            val (figures, chart) = page()
            assertEquals("$figures", 4, figures.size)
            runOnUiThread { shown = unstated to "l0" }
            waitUntil(TIMEOUT) { said(Regex("^5[.,]1, ${Regex.escape(localized("labs.unit.missing"))}")).isNotEmpty() }
            val (figuresBeside, chartBeside) = page()
            assertEquals(figures, figuresBeside)
            assertEquals(chart.size, chartBeside.size)
            // The ground below the card runs by a shade.
            fun Int.channels() = listOf(this shr 16 and 0xFF, this shr 8 and 0xFF, this and 0xFF)
            val drawn = chart.indices.count { at -> chart[at].channels().zip(chartBeside[at].channels()).any { (one, other) -> abs(one - other) > 8 } }
            assertEquals("pixels of the chart that changed", 0, drawn)
            assertEquals("the unit of the marker is not put behind it", emptyList<String>(), said(Regex("5[.,]1 ?mg/dl")))
        }
    }

    @Test fun labsWithAnUnstatedUnit() {
        page("labs-unstated-unit", MoreRoute.labs, world { hasUnstatedUnit = true }, "labs.byType.item") {
            onNode(hasContentDescription(localized("labs.unit.missing"), substring = true)).assertExists()
        }
    }

    /** Down the way a person goes: from the list to the marker, to all of its values, to one of them. */
    @Test fun allValues() {
        page("lab-history", MoreRoute.labs, settled = "labs.byType.item") {
            tap("labs.byType.item")
            waitFor("biomarker.detail.showAll")
            settle()
            onNodeWithTag("biomarker.detail.showAll", useUnmergedTree = true).performScrollTo()
            tap("biomarker.detail.showAll")
        }
        assertEquals("a page over the marker", 2, path.size)
    }

    @Test fun reading() {
        val world = world().loaded()
        page("lab-reading", LabResultRoute(world.lab("l1")), world, "labs.detail.menu") {
            waitForText("labs.detail.note")
            onNodeWithTag("related.row.document", useUnmergedTree = true).performScrollTo().performClick()
        }
        assertEquals(listOf("d1"), openedAddresses)
    }

    @Test fun convertedReading() {
        val world = world().loaded()
        page("lab-reading-converted", LabResultRoute(world.lab("c1")), world, "labs.detail.menu") { waitForText("labs.detail.note") }
    }

    @Test fun readingInWords() {
        val world = world().loaded()
        page("lab-reading-words", LabResultRoute(world.lab("n1")), world, "labs.detail.menu") { waitForText("labs.detail.note") }
    }

    /** The value the list knew stands, the note comes once there is a network again. */
    @Test fun readingOffline() {
        val world = world().loaded()
        world.goOffline()
        page("lab-reading-offline", LabResultRoute(world.lab("l1")), world, "labs.detail.menu")
    }

    @Test fun readingFailed() {
        val world = world { instead["labs/l1"] = 503 to "{}" }.loaded()
        page("lab-reading-failed", LabResultRoute(world.lab("l1")), world, "labs.detail.menu") { waitForText("labs.detail.loadFailed") }
    }

    // MARK: - The catalogue

    @Test fun catalogue() {
        page("lab-catalogue", LabCatalogRoute, settled = "biomarker.catalog.row")
    }

    @Test fun catalogueEmpty() {
        page("lab-catalogue-empty", LabCatalogRoute, world(State.none), "biomarker.empty.add")
    }

    @Test fun newMarker() {
        val world = world(State.none).loaded()
        sheet("lab-marker-new", "biomarker.editor.name", before = {
            onNodeWithTag("biomarker.editor.name").performTextInput("Homocystein")
            onNodeWithTag("biomarker.editor.unit").performTextInput("µmol/l")
        }) { BiomarkerEditorSheet(world.container.labsStore, null) }
    }

    @Test fun editMarker() {
        val world = world().loaded()
        sheet("lab-marker-edit", "biomarker.editor.name") { BiomarkerEditorSheet(world.container.labsStore, world.marker("ldl")) }
    }

    @Test fun seeds() {
        val world = world(State.none).loaded()
        sheet("lab-marker-seeds", "biomarker.editor.seed", before = {
            tap("biomarker.editor.seed")
            waitFor("biomarker.editor.seed.ldl")
        }) { BiomarkerEditorSheet(world.container.labsStore, null) }
    }

    @Test fun aliases() {
        val world = world().loaded()
        sheet("lab-aliases", "labs.aliases.field") { BiomarkerAliasesSheet(world.container.labsStore, world.marker("ldl")) }
    }

    @Test fun units() {
        val world = world().loaded()
        sheet("lab-units", "labs.units.unitField") { BiomarkerUnitsSheet(world.container.labsStore, world.marker("ldl")) }
    }

    @Test fun merge() {
        val world = world().loaded()
        sheet("lab-merge", "labs.merge.candidate.ldl2", before = {
            tap("labs.merge.candidate.ldl2")
            onNodeWithTag("labs.merge.check", useUnmergedTree = true).performScrollTo()
            tap("labs.merge.check")
            waitFor("labs.merge.preview")
        }) { BiomarkerMergeSheet(world.container.labsStore, world.marker("ldl")) }
        assertTrue(world.writes.toString(), world.writes.single().startsWith("POST biomarkers/ldl/merge") && "\"dryRun\":true" in world.writes.single())
    }

    @Test fun mergeBegins() {
        val world = world().loaded()
        sheet("lab-merge-start", "labs.merge.check") { BiomarkerMergeSheet(world.container.labsStore, world.marker("ldl")) }
    }

    @Test fun merged() {
        val world = world().loaded()
        sheet("lab-merge-done", "labs.merge.candidate.ldl2", before = {
            tap("labs.merge.candidate.ldl2")
            onNodeWithTag("labs.merge.check", useUnmergedTree = true).performScrollTo()
            tap("labs.merge.check")
            waitFor("labs.merge.confirm")
            settle()
            onNodeWithTag("labs.merge.confirm", useUnmergedTree = true).performScrollTo()
            tap("labs.merge.confirm")
            world.instead["biomarkers/ldl/merge"] = 200 to """{"dryRun":false,"sources":[],"movedReadings":3,"convertedReadings":0,"aliasesAdded":["LDL direkt"],"mergeId":"m1","adoptedPanel":"Hausarzt"}"""
            onAllNodes(hasText(localized("labs.merge.confirm")) and hasClickAction()).onLast().performClick()
            waitFor("labs.merge.done")
        }) { BiomarkerMergeSheet(world.container.labsStore, world.marker("ldl")) }
    }

    // MARK: - Forms

    @Test fun addReading() {
        page("lab-add", MoreRoute.labs, settled = "labs.byType.item") {
            tap("labs.toolbar.add")
            waitFor("labs.add.value")
            onNodeWithTag("labs.add.value", useUnmergedTree = true).performTextInput("4,2")
        }
    }

    /** A marker brings its unit, and offers the other ones a report may print. */
    @Test fun addReadingOfMarker() {
        val world = world().loaded()
        sheet("lab-add-marker", "labs.add.biomarker", before = {
            onNode(hasText(localized("labs.add.biomarker.none")), useUnmergedTree = true).performClick()
            waitForIdle()
            onAllNodes(hasText("LDL-Cholesterin") and hasClickAction()).onLast().performClick()
            waitFor("labs.add.markerUnit")
            tap("labs.add.markerUnit")
            onNodeWithTag("labs.add.value", useUnmergedTree = true).performTextInput("3")
        }) { AddLabResultSheet(world.container.labsStore) { VisitSuggestions(emptyList(), null) } }
    }

    /** The marker has no unit yet: the sentence of the server, and the way to give it one. */
    @Test fun addReadingRefused() {
        val world = world().loaded()
        world.instead["labs"] = 422 to """{"data":null,"error":"The marker has no unit","meta":{"errorCode":"labs.unit.unset"}}"""
        sheet("lab-add-refused", "labs.add.analyte", before = {
            onNodeWithTag("labs.add.analyte", useUnmergedTree = true).performTextInput("TSH")
            onNodeWithTag("labs.add.value", useUnmergedTree = true).performTextInput("2")
            onNodeWithTag("hl.sheet.confirm", useUnmergedTree = true).performClick()
            waitFor("labs.add.setMarkerUnit")
            settle()
            onNodeWithTag("labs.add.setMarkerUnit", useUnmergedTree = true).performScrollTo()
        }) { AddLabResultSheet(world.container.labsStore) { VisitSuggestions(emptyList(), null) } }
    }

    /** Over the long press of a row, where the edit stands beside the delete. */
    @Test fun editReading() {
        page("lab-edit", MoreRoute.labs, settled = "labs.byType.item") {
            onNode(hasText(localized("labs.sort.chronological"))).performClick()
            waitFor("labs.chronological.item")
            onAllNodesWithTag("labs.chronological.item", useUnmergedTree = true).onFirst().performTouchInput { longClick() }
            waitForIdle()
            onAllNodes(hasText(localized("labs.edit.action"))).onLast().performClick()
            waitForText("labs.edit.title")
        }
    }

    // MARK: - Scan

    private fun consented(change: RecordsWorld.() -> Unit = {}): RecordsWorld = world(change = change).loaded().apply {
        container.aiConsentStore.grantServerManaged()
        runBlocking { container.moduleGate.load() }
    }

    @Test fun scan() {
        val world = consented()
        sheet("lab-scan", "labs.scan.library") { LabScanSheet(world.container) }
    }

    @Test fun scanWithoutConsent() {
        val world = world().apply { runBlocking { container.moduleGate.load() } }
        sheet("lab-scan-consent", "labs.scan.settings") { LabScanSheet(world.container) }
    }

    @Test fun scanUnavailable() {
        val world = consented { ocr = """{"available":true,"mode":"text","pdfSupported":false}""" }
        sheet("lab-scan-unavailable", "labs.scan.refusal") { LabScanSheet(world.container) }
    }

    @Test fun scanRunning() {
        val world = consented()
        val state = LabScanState(world.container).apply { scan.beginServerRead() }
        sheet("lab-scan-running", "labs.ocr.cancel") { LabScanSheet(world.container, state) }
    }

    private fun review(world: RecordsWorld, report: String = world.scanned): LabScanState =
        LabScanState(world.container).apply { scan.ingest(hlJson.decodeFromString<LabsOCRExtractResult>(report)) }

    @Test fun scanReview() {
        val world = consented()
        val state = review(world)
        sheet("lab-scan-review", "labs.scan.review.batchDate") { LabScanSheet(world.container, state) }
        assertEquals("the unit \"1\" was read, not chosen", 4, state.scan.rows.size)
    }

    /** What was looked through goes to the server once. A value it cannot take stays, with the reason. */
    @Test fun scanSaved() {
        val world = consented { committed = """{"inserted":[{},{}],"skipped":[{"analyte":"LDL-Cholesterin","reason":"unit_mismatch"}]}""" }
        sheet("lab-scan-saved", "labs.scan.review.batchDate", before = {
            onNodeWithTag("hl.sheet.confirm", useUnmergedTree = true).performClick()
            waitFor("labs.scan.review.summary")
        }) { LabScanSheet(world.container, remember { review(world) }) }
        assertEquals(1, world.writes.count { it.startsWith("POST labs/ocr/commit") })
    }

    @Test fun scanReviewFurtherDown() {
        val world = consented()
        val state = review(world)
        sheet("lab-scan-review-below", "labs.scan.review.batchDate", before = {
            onAllNodesWithTag("labs.scan.review.marker", useUnmergedTree = true).onLast().performScrollTo()
        }) { LabScanSheet(world.container, state) }
    }

    /** The report prints another unit than the marker keeps: how it is converted, and what is stored. */
    @Test fun scanConverts() {
        val world = consented()
        sheet("lab-scan-converts", "labs.scan.review.unitConverts", before = {
            onNodeWithTag("labs.scan.review.unitConverts", useUnmergedTree = true).performScrollTo()
        }) { LabScanSheet(world.container, remember { review(world, world.scannedInOtherUnit) }) }
    }

    @Test fun scanMarkerPicker() {
        val world = consented()
        sheet("lab-scan-marker", "labs.scan.review.marker", before = {
            tap("labs.scan.review.marker")
            waitFor("labs.scan.marker.row")
        }) { LabScanSheet(world.container, remember { review(world) }) }
    }

    /** Without a marker the name alone still puts the value under one, and the sheet says so. */
    @Test fun scanUnlinked() {
        val world = consented()
        sheet("lab-scan-unlinked", "labs.scan.review.marker", before = {
            tap("labs.scan.review.marker")
            waitFor("labs.scan.marker.none")
            tap("labs.scan.marker.none")
            waitFor("labs.scan.review.landsAt")
            onAllNodesWithTag("labs.scan.review.landsAt", useUnmergedTree = true).onFirst().performScrollTo()
        }) { LabScanSheet(world.container, remember { review(world) }) }
    }

    @Test fun scanFailed() {
        val state = LabScanState(consented().container)
        runBlocking { state.server.loadCapability() }
        state.scan.report(LabScanStore.Failure.Server(LabsOCRFailure.outputLimit))
        sheet("lab-scan-failed", "labs.scan.failure") { HLSheetScaffold(localized("labs.scan.title")) { state.Chooser() } }
    }

    // MARK: - Imaging

    @Test fun imaging() {
        page("imaging", MoreRoute.imaging, settled = "imaging.list.row")
    }

    /** One kind chosen: the other exams are gone, and the button of the filter is lit. */
    @Test fun imagingFiltered() {
        page("imaging-filter", MoreRoute.imaging, settled = "imaging.list.row") {
            tap("imaging.toolbar.filter")
            onNode(hasText(localized("imaging.modality.MRI")) and hasAnyAncestor(isPopup())).performClick()
            waitForIdle()
            tap("imaging.toolbar.filter")
        }
    }

    @Test fun imagingEmpty() {
        page("imaging-empty", MoreRoute.imaging, world(State.none), "imaging.empty.add") {
            tap("imaging.empty.add")
            waitFor("imaging.sheet")
            onNodeWithTag("hl.sheet.close", useUnmergedTree = true).performClick()
            waitForIdle()
        }
    }

    @Test fun imagingLoading() {
        page("imaging-loading", MoreRoute.imaging, world(State.silent), settled = null)
    }

    @Test fun imagingFailed() {
        page("imaging-failed", MoreRoute.imaging, world(State.refused), settled = null) { waitForText("async.list.error.title") }
    }

    @Test fun imagingOffline() {
        val world = world()
        runBlocking { world.container.imagingStore.load() }
        world.goOffline()
        page("imaging-offline", MoreRoute.imaging, world, "imaging.list.row")
    }

    @Test fun exam() {
        page("imaging-exam", ImagingExamRoute("e1"), settled = "imaging.detail.facts") {
            onAllNodesWithTag("imaging.document.row", useUnmergedTree = true).onFirst().performScrollTo().performClick()
        }
        assertEquals(listOf("d1"), openedAddresses)
    }

    @Test fun examGone() {
        val world = world { instead["imaging/gone"] = 404 to """{"data":null,"error":"gone","errorCode":"imaging.notFound"}""" }
        page("imaging-exam-gone", ImagingExamRoute("gone"), world, "imaging.detail.notFound")
    }

    @Test fun examMenu() {
        page("imaging-exam-menu", ImagingExamRoute("e1"), settled = "imaging.detail.facts") {
            tap("imaging.detail.menu")
            waitFor("imaging.detail.edit")
        }
    }

    /** Opened from the list it stands without a network. */
    @Test fun examOffline() {
        val world = world()
        runBlocking { world.container.imagingStore.load() }
        world.goOffline()
        page("imaging-exam-offline", ImagingExamRoute("e1"), world, "imaging.detail.facts")
    }

    @Test fun examFailed() {
        page("imaging-exam-failed", ImagingExamRoute("e1"), world { instead["imaging/e1"] = 503 to "{}" }, settled = "async.list.error.retry")
    }

    @Test fun newExam() {
        val world = world(State.none)
        sheet("imaging-new", "imaging.sheet", before = {
            onNodeWithTag("imaging.field.bodyPart", useUnmergedTree = true).performTextInput("Knie")
        }) { ImagingExamSheet(world.container, null, ImagingPermissions.owner) }
    }

    @Test fun editExam() {
        val world = world()
        runBlocking { world.container.imagingStore.load() }
        val exam = world.container.imagingStore.exam("e1")!!
        sheet("imaging-edit", "imaging.sheet") { ImagingExamSheet(world.container, exam, ImagingPermissions.owner) }
    }

    @Test fun editExamSaved() {
        val world = world()
        runBlocking { world.container.imagingStore.load() }
        val exam = world.container.imagingStore.exam("e1")!!
        drive({ ImagingExamSheet(world.container, exam, ImagingPermissions.owner) }) {
            waitFor("imaging.sheet")
            onNodeWithTag("imaging.field.facility", useUnmergedTree = true).performTextReplacement("Radiologie am Markt")
            onNodeWithTag("hl.sheet.confirm", useUnmergedTree = true).performClick()
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.writes.isNotEmpty()
            }
        }
        assertEquals("only what changed goes out", """PATCH imaging/e1 {"facility":"Radiologie am Markt"}""", world.writes.single())
    }

    @Test fun editExamDocuments() {
        val world = world()
        runBlocking { world.container.imagingStore.load() }
        val exam = world.container.imagingStore.exam("e1")!!
        sheet("imaging-edit-documents", "imaging.sheet", before = {
            onNodeWithTag("imaging.documents.pick", useUnmergedTree = true).performScrollTo()
        }) { ImagingExamSheet(world.container, exam, ImagingPermissions.owner) }
    }

    @Test fun pickDocuments() {
        val world = world()
        sheet("imaging-pick-documents", "imaging.sheet", before = {
            onNodeWithTag("imaging.documents.pick", useUnmergedTree = true).performScrollTo().performClick()
            waitFor("imaging.picker.row")
            tap("imaging.picker.row")
        }) { ImagingExamSheet(world.container, null, ImagingPermissions.owner) }
    }

    private fun files(vararg readable: Boolean) = readable.mapIndexed { index, isReadable ->
        PickedFile("Befund ${index + 1}.pdf", "application/pdf") { if (isReadable) "file $index".encodeUtf8() else null }
    }

    /** There is no way past an upload under way: neither closed nor saved. */
    @Test fun examUploading() {
        val held = CountDownLatch(1)
        val world = world(State.none) { heldUpload = held }
        lateinit var state: ImagingExamState
        try {
            sheet("imaging-uploading", "imaging.sheet", before = {
                runOnIdle { Task { state.upload(files(true)) } }
                waitUntil(TIMEOUT) { waitForIdle(); world.writes.isNotEmpty() }
                onNodeWithTag("imaging.documents.upload", useUnmergedTree = true).performScrollTo()
                onNodeWithTag("hl.sheet.close", useUnmergedTree = true).performClick()
                waitForIdle()
                onNodeWithTag("imaging.sheet").assertExists()
            }) { ImagingExamSheet(remember { ImagingExamState(world.container, null, ImagingPermissions.owner).also { state = it } }) }
        } finally {
            held.countDown()
        }
    }

    /** One of three went through: how many of how many, and another try for the refused one alone. */
    @Test fun examUploadRefused() {
        val world = world(State.none)
        lateinit var state: ImagingExamState
        sheet("imaging-upload-refused", "imaging.sheet", before = {
            synchronized(world.uploads) { world.uploads.clear(); world.uploads += listOf(201, 429) }
            runOnIdle { Task { state.upload(files(true, true, false)) } }
            waitFor("documents.upload.retry")
            settle()
            onNodeWithTag("documents.upload.retry", useUnmergedTree = true).performScrollTo()
            assertEquals(localized("documents.upload.partial", 1, 3), state.uploadError)
            assertEquals(1, state.refused.size)
        }) { ImagingExamSheet(remember { ImagingExamState(world.container, null, ImagingPermissions.owner).also { state = it } }) }
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
