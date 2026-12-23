package dev.healthlog.android.screens.medications

import androidx.compose.ui.test.hasAnyAncestor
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
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.openMedicationDetail
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.localized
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
        capture(name, before = { before(world) }) { MedicationsScreen(world.container, addMedicationSheet = {}) }
    }

    private fun list(name: String, before: ComposeContentTestRule.(MedicationsWorld) -> Unit = {}) = screen(name, MedicationsWorld.Mode.filled) { world ->
        waitForTag("medications.card.compliance.lis")
        waitUntil(TIMEOUT) { !world.container.medicationsStore.isLoading }
        before(world)
    }

    private fun page(
        name: String,
        id: String = "lis",
        focus: MedicationDetailRoute.Focus = MedicationDetailRoute.Focus.overview,
        mode: MedicationsWorld.Mode = MedicationsWorld.Mode.filled,
        before: ComposeContentTestRule.(MedicationsWorld) -> Unit = {},
    ) = screen(name, mode) { world ->
        waitUntil(TIMEOUT) { world.container.medicationsStore.hasLoadedMedications && !world.container.medicationsStore.isLoading }
        runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute(id, focus)) }
        waitForTag("med.history.showAll")
        waitForTag("medications.detail.inventory")
        before(world)
    }

    @Test
    fun list() = list("medications-list")

    @Test
    fun listEnd() = list("medications-list-end") {
        repeat(2) {
            onAllNodes(hasText(localized("medications.section.list.expand"))).onFirst().performScrollTo().performClick()
            waitForIdle()
        }
        onNodeWithTag("medications.archived.restore.old").performScrollTo()
    }

    @Test
    fun listMenu() = list("medications-list-menu") {
        onNodeWithTag("medications.card.lis").performTouchInput { longClick(topCenter) }
    }

    @Test
    fun listLoading() = screen("medications-list-loading", MedicationsWorld.Mode.silent) {}

    @Test
    fun listEmpty() = screen("medications-list-empty", MedicationsWorld.Mode.empty) { waitForTag("medications.empty") }

    @Test
    fun listError() = screen("medications-list-error", MedicationsWorld.Mode.broken) { world ->
        waitUntil(TIMEOUT) { world.container.medicationsStore.error != null }
    }

    @Test
    fun intakeForm() = list("medications-intake-form") {
        onNode(hasContentDescription(localized("med.dose.action.take")).and(hasAnyAncestor(hasTestTag("medications.card.nap"))))
            .performScrollTo().performTouchInput { longClick() }
        onNode(hasText(localized("med.card.action.deviating_dose"))).performClick()
        waitForTag("med.intake_form.dose")
        waitForTag("med.intake_form.outcome")
    }

    @Test
    fun detail() = page("medication-detail")

    @Test
    fun detailDue() = page("medication-detail-due", "nap")

    @Test
    fun detailHistory() = page("medication-detail-history", focus = MedicationDetailRoute.Focus.compliance) {
        onNodeWithTag("med.history.showAll").performScrollTo()
    }

    @Test
    fun detailEnd() = page("medication-detail-end") {
        onNodeWithTag("med.courses.advanced").performScrollTo().performClick()
        waitForTag("med.courses.start")
        onNodeWithTag("related.row.medication").performScrollTo()
    }

    @Test
    fun fullHistory() = page("medication-history") { onNodeWithTag("med.history.showAll").performScrollTo().performClick() }

    @Test
    fun olderServer() = page("medication-detail-older-server", mode = MedicationsWorld.Mode.olderServer) {
        onNodeWithTag("med.history.showAll").performScrollTo()
    }
}

internal const val TIMEOUT = 20_000L

internal fun ComposeContentTestRule.waitForTag(tag: String) = waitUntil(TIMEOUT) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
