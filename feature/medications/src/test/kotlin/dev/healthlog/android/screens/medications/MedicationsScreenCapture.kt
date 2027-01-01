package dev.healthlog.android.screens.medications

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.screens.insights.InsightsMedicationsPage
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.After
import org.junit.Test

/** The tab and the page of a medication, each state once. */
class MedicationsScreenCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: MedicationsWorld? = null

    @After
    fun letGo() {
        world?.close()
    }

    private fun screen(name: String, mode: MedicationsWorld.Mode, before: ComposeContentTestRule.(MedicationsWorld) -> Unit) {
        val world = MedicationsWorld(mode).also { world = it }
        world.container.medicationVisibilityStore.hide("hid")
        capture(name, before = { before(world) }) { MedicationsTab(world.container) }
    }

    /** The page of the insights: how the medications are taken, over the same store. */
    private fun insights(name: String, mode: MedicationsWorld.Mode, before: ComposeContentTestRule.(MedicationsWorld) -> Unit) {
        val world = MedicationsWorld(mode).also { world = it }
        capture(name, before = { before(world) }) {
            // The pager reads the medications before it shows this page.
            LaunchedEffect(Unit) { world.container.medicationsStore.load() }
            InsightsMedicationsPage(world.container, onOpen = {}, onAdd = {}, info = HLInfoContent(title = localized("Medications"), identifier = "info", about = localized("Medications")), onBack = {})
        }
    }

    @Test
    fun insights() = insights("insights-medications", MedicationsWorld.Mode.filled) { world ->
        waitForTag("insights.medications.card.lis")
        waitFor { !world.container.medicationsStore.isLoading }
    }

    @Test
    fun insightsEmpty() = insights("insights-medications-empty", MedicationsWorld.Mode.empty) { world -> waitFor { world.container.medicationsStore.hasLoadedMedications } }

    @Test
    fun insightsFailed() = insights("insights-medications-failed", MedicationsWorld.Mode.broken) { world -> waitFor { world.container.medicationsStore.error != null } }

    private fun list(name: String, before: ComposeContentTestRule.(MedicationsWorld) -> Unit = {}) = screen(name, MedicationsWorld.Mode.filled) { world ->
        waitForTag("medications.card.compliance.lis")
        waitFor { !world.container.medicationsStore.isLoading }
        before(world)
    }

    private fun page(
        name: String,
        id: String = "lis",
        focus: MedicationDetailRoute.Focus = MedicationDetailRoute.Focus.overview,
        mode: MedicationsWorld.Mode = MedicationsWorld.Mode.filled,
        before: ComposeContentTestRule.(MedicationsWorld) -> Unit = {},
    ) = screen(name, mode) { world ->
        waitFor { world.container.medicationsStore.hasLoadedMedications && !world.container.medicationsStore.isLoading }
        runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute(id, focus)) }
        waitForTag("med.history.showAll")
        waitForTag("medications.detail.inventory")
        before(world)
    }

    @Test
    fun list() = list("25a-meds-top")

    @Test
    fun listEnd() = list("25a-meds-end") {
        repeat(2) {
            onAllNodes(hasText(localized("medications.section.list.expand"))).onFirst().performScrollTo().performClick()
            waitForIdle()
        }
        onNodeWithTag("medications.archived.restore.old").performScrollTo()
    }

    /** An ended course stands among the inactive ones and opens, a paused one is restored. */
    @Test
    fun listCourses() = screen("25a-meds-courses", MedicationsWorld.Mode.courses) { world ->
        waitFor { world.container.medicationsStore.hasLoadedMedications && !world.container.medicationsStore.isLoading }
        waitFor { onAllNodesWithTag("medications.appleHealth.scheduleHint.mir", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText(localized("medications.section.list.expand"))).onFirst().performScrollTo().performClick()
        waitForTag("medications.archived.restore.old")
        onNodeWithTag("medications.archived.open.end").performScrollTo()
    }

    @Test
    fun listMenu() = list("25a-meds-menu") {
        onNodeWithTag("medications.card.lis").performTouchInput { longClick(topCenter) }
    }

    @Test
    fun listLoading() = screen("25a-meds-loading", MedicationsWorld.Mode.silent) { world -> waitFor { world.container.medicationsStore.isLoading } }

    @Test
    fun listEmpty() = screen("25a-meds-empty", MedicationsWorld.Mode.empty) { waitForTag("medications.empty") }

    @Test
    fun listError() = screen("25a-meds-error", MedicationsWorld.Mode.broken) { world ->
        waitFor { world.container.medicationsStore.error != null }
    }

    /** Somebody took the dose before: the reason stands at the top, and the row shows the first dose. */
    @Test
    fun listRefused() = list("25a-meds-refused") { world ->
        world.takenElsewhereVia = "WEB"
        onNode(hasContentDescription("${localized("med.dose.action.take")},", substring = true).and(hasClickAction()).and(hasAnyAncestor(hasTestTag("medications.card.nap"))))
            .performScrollTo().performClick()
        waitForTag("hl.errorBanner")
        waitFor { !world.container.medicationsStore.isLoading }
        onNodeWithTag("medications.header.addButton").performScrollTo()
    }

    @Test
    fun customize() = list("16-meds-customize") {
        onNodeWithTag("medications.header.customizeButton").performClick()
        waitForTag("medications.layout.handle.lis")
    }

    @Test
    fun intakeForm() = list("16-meds-quick-form") {
        openDeviatingDose()
        waitForTag("med.intake_form.dose")
        waitForTag("med.intake_form.outcome")
    }

    /** The doses of the day could not be read: the form says that it does not know, and does not call it an extra dose. */
    @Test
    fun intakeFormUnresolved() = list("med-intake-form-unresolved") { world ->
        world.historyIsDown = true
        openDeviatingDose()
        waitFor { onAllNodes(hasText(localized("med.intake_form.unresolved"))).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Ten past midnight: the open dose is the one of last evening, and its day stands with it. */
    @Test
    fun intakeFormOverMidnight() {
        val world = MedicationsWorld().also { world = it }
        world.historyRows = """{"from":"2026-11-29T17:00:00Z","to":"2026-12-01T04:59:59Z","hasExpectedSlots":true,"rows":[
            {"kind":"slot","at":"2026-11-29T21:00:00Z","timeOfDay":"22:00","status":"missed","intake":null},
            {"kind":"slot","at":"2026-11-30T07:00:00Z","timeOfDay":"08:00","status":"upcoming","intake":null}
        ]}"""
        capture(
            "med-intake-form-midnight", moment = Instant.parse("2026-11-29T23:10:00Z"),
            before = {
                waitForTag("med.intake_form.count_near")
                waitForTag("med.intake_form.outcome")
            },
        ) {
            val store = world.container.medicationsStore
            LaunchedEffect(Unit) { store.load() }
            Sheet(store.hasLoadedMedications, {}) { MedicationIntakeForm(store, preselectedMedicationID = "nap") {} }
        }
    }

    @Test
    fun detail() = page("25a-med-detail-top")

    @Test
    fun detailDue() = page("25a-med-detail-due", "nap")

    @Test
    fun detailRefused() = page("25a-med-detail-refused", "nap") { world ->
        world.takenElsewhereVia = "WEB"
        onNodeWithTag("MedicationDetail.dose.skip").performScrollTo().performClick()
        waitForTag("hl.errorBanner")
        // The buttons also go while the skip is on its way. The page is done when the dose says when it was taken.
        // First it says only that it was taken: that it was late comes with the answer of the server.
        val late = localized("med.dose.state.taken_late")
        val dose = hasTestTag("MedicationDetail.dose.state") and (hasText(late, substring = true) or hasContentDescription(late, substring = true))
        waitFor { onAllNodes(dose).fetchSemanticsNodes().isNotEmpty() && !world.container.medicationsStore.isLoading }
    }

    @Test
    fun detailHistory() = page("25a-med-detail-history", focus = MedicationDetailRoute.Focus.compliance) {
        onNodeWithTag("med.history.showAll").performScrollTo()
    }

    @Test
    fun detailEnd() = page("25a-med-detail-end") {
        onNodeWithTag("med.courses.advanced").performScrollTo().performClick()
        waitForTag("med.courses.start")
        settle()
        onNodeWithTag("related.row.medication").performScrollTo()
    }

    @Test
    fun course() = page("25a-med-course") {
        onNodeWithTag("med.courses.advanced").performScrollTo().performClick()
        waitForTag("med.courses.row.c1")
        settle()
        onNodeWithTag("med.courses.row.c1").performScrollTo().performClick()
        waitForTag("med.courses.edit.delete")
    }

    @Test
    fun fullHistory() = page("25a-med-history") { onNodeWithTag("med.history.showAll").performScrollTo().performClick() }
}

internal const val TIMEOUT = 30_000L

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.waitFor(condition: () -> Boolean) = waitUntil(TIMEOUT) {
    waitForIdle()
    condition()
}

/** The long press on "Take" of Naproxen and the other dose in its menu. An answer that moves the list takes the button from under the finger. */
internal fun ComposeContentTestRule.openDeviatingDose() {
    val other = hasText(localized("med.card.action.deviating_dose"))
    settle()
    onNode(hasContentDescription("${localized("med.dose.action.take")},", substring = true).and(hasClickAction()).and(hasAnyAncestor(hasTestTag("medications.card.nap"))))
        .performScrollTo().performTouchInput { longClick() }
    waitFor { onAllNodes(other).fetchSemanticsNodes().isNotEmpty() }
    onAllNodes(other).onFirst().performClick()
}

internal fun ComposeContentTestRule.waitForTag(tag: String) = waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
