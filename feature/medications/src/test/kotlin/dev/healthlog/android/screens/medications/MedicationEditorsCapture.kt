package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.screens.settings.sub.SettingsInjectionSitesScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.injectionSitePrefsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.scrollTo
import dev.healthlog.android.testing.capture.settle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every form of a medication that changes something, and the journals of its page. */
class MedicationEditorsCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: MedicationsWorld? = null

    @After
    fun letGo() {
        world?.close()
        ServerFeatureMirror.shared.store(null)
    }

    private fun open(mode: MedicationsWorld.Mode = MedicationsWorld.Mode.journals): MedicationsWorld {
        val opened = MedicationsWorld(mode).also { world = it }
        ServerFeatureMirror.shared.store(ServerFeatures(trackIntake = true))
        ServerFeatureKeys.record(ServerFeatureKey.entries.map { it.rawValue })
        return opened
    }

    private fun ComposeContentTestRule.waitForTag(tag: String) =
        waitUntil(10_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeContentTestRule.tap(tag: String) {
        waitForTag(tag)
        scrollTo(onAllNodesWithTag(tag).onLast())
        onAllNodesWithTag(tag).onLast().performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.show(tag: String) {
        waitForTag(tag)
        scrollTo(onAllNodesWithTag(tag, useUnmergedTree = true).onFirst())
        waitForIdle()
    }

    /** The journals come after the page and push what is below them down. */
    private fun ComposeContentTestRule.settle(world: MedicationsWorld, from: Int) {
        waitFor { world.asked.drop(from).any { it.path.substringBefore('?').endsWith("/side-effects") } }
        // Not asleep: the page needs this thread to draw the last answer.
        var seen = -1
        var since = 0L
        waitFor {
            if (seen != world.asked.size || world.open.get() > 0) {
                seen = world.asked.size
                since = System.nanoTime()
            }
            System.nanoTime() - since > 300_000_000
        }
    }

    private fun page(name: String, id: String, mode: MedicationsWorld.Mode = MedicationsWorld.Mode.journals, before: ComposeContentTestRule.() -> Unit) {
        val world = open(mode)
        capture(name, before = {
            waitFor { world.container.medicationsStore.hasLoadedMedications && !world.container.medicationsStore.isLoading }
            // The page is shown more than once, and what an earlier showing asked says nothing about this one.
            val from = world.asked.size
            runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute(id, MedicationDetailRoute.Focus.overview)) }
            settle(world, from)
            before()
        }) { MedicationsTab(world.container) }
    }

    // MARK: The page

    @Test fun effect() = page("med-effect", "lis") { show("med.wirkung.retarget") }

    @Test fun sideEffects() = page("med-side-effects", "lis") { show("glp1.sideEffect.add") }

    @Test fun sideEffectForm() = page("med-side-effect-form", "lis") {
        tap("glp1.sideEffect.add")
        waitForTag("glp1.sideEffect.severity")
    }

    @Test fun phases() = page("med-phases", "lis") {
        tap("med.reminders.adjust")
        waitForTag("med.phases.reset")
    }

    @Test fun drugLevel() = page("glp1-level", "tru") { show("medication.drugLevel.chart") }

    @Test fun weight() = page("glp1-weight", "tru") { show("med.glp1Weight") }

    @Test fun titration() = page("glp1-titration", "tru") { show("glp1.titration.add") }

    @Test fun titrationForm() = page("glp1-titration-form", "tru") {
        tap("glp1.titration.add")
        waitForTag("glp1.titration.dose")
    }

    @Test fun pens() = page("glp1-pens", "tru") { show("glp1.pen.add") }

    @Test fun penForm() = page("glp1-pen-form", "tru") {
        tap("glp1.pen.add")
        waitForTag("glp1.pen.manufacturer")
    }

    @Test fun sites() = page("glp1-sites", "tru") { show("glp1.site.thigh_left") }

    @Test fun emptyJournals() = page("glp1-empty", "tru", MedicationsWorld.Mode.filled) { show("glp1.add.pen") }

    @Test fun supply() = page("med-supply-form", "lis") {
        tap("medications.detail.inventory.item.box-1")
        waitForTag("med.inventory.editor.units")
    }

    @Test fun supplyMinimum() = page("med-supply-minimum", "lis", MedicationsWorld.Mode.supply) { show("medications.detail.inventory.item.box-2") }

    @Test fun supplyMinimumForm() = page("med-supply-minimum-form", "lis", MedicationsWorld.Mode.supply) {
        tap("medications.detail.inventory.minimum")
        waitForTag("med.inventory.minimum.doses")
    }

    @Test fun supplyUncounted() = page("med-supply-uncounted", "cre", MedicationsWorld.Mode.supply) { show("medications.detail.inventory.item.tube-2") }

    @Test fun supplyUsedUp() = page("med-supply-used-up", "cre", MedicationsWorld.Mode.supply) {
        tap("medications.detail.inventory.item.tube-2")
        waitForTag("med.inventory.editor.notusedup")
    }

    @Test fun supplyNew() = page("med-supply-new", "lis") {
        tap("medications.detail.inventory.register")
        waitForTag("med.inventory.editor.type")
    }

    @Test fun course() = page("med-course-form", "lis") {
        tap("med.courses.advanced")
        tap("med.courses.row.c1")
        waitForTag("med.courses.edit.delete")
    }

    /** The earlier plans are a card of their own under the courses, with the gap between two cards. */
    @Test fun earlierPlans() = page("med-plan-history", "lis") {
        tap("med.courses.advanced")
        show("med.plan.history")
        val gap = onNodeWithTag("med.plan.history").getUnclippedBoundsInRoot().top - onNodeWithTag("med.courses.section").getUnclippedBoundsInRoot().bottom
        assertEquals(HLLayout.cardGap.value, gap.value, 0.5f)
    }

    @Test fun composition() = page("med-composition", "vit") { show("medications.composition") }

    @Test fun compositionForm() = page("med-composition-form", "vit") {
        tap("medications.composition.edit")
        waitForTag("medications.composition.edit.addRow")
    }

    // MARK: The editor

    private fun edit(name: String, id: String = "lis", landing: EditMedicationSheet.Landing = EditMedicationSheet.Landing.top, change: (Medication) -> Medication = { it }, before: ComposeContentTestRule.() -> Unit = {}) {
        val world = open()
        val screen = capture(name, before = {
            waitForTag("EditMedication.name")
            before()
        }) { Loaded(world.container, id) { medication -> Sheet(true, {}) { EditMedicationSheet(world.container, change(medication), onSaved = {}, landing = landing) } } }
        assertTrue(screen.elements.any { it.id == "hl.sheet.confirm" })
    }

    @Composable
    private fun Loaded(container: AppContainer, id: String, content: @Composable (Medication) -> Unit) {
        MedicationsTab(container)
        container.medicationsStore.medications.firstOrNull { it.id == id }?.let { content(it) }
    }

    @Test fun edit() = edit("med-edit")

    @Test fun editPlan() = edit("med-edit-plan", landing = EditMedicationSheet.Landing.schedule)

    @Test fun editDose() = edit("med-edit-dose", landing = EditMedicationSheet.Landing.dose)

    @Test fun editEnd() = edit("med-edit-end") { show("med.edit.lifecycle.end") }

    @Test fun editRecord() = edit("med-edit-record", "vit")

    // MARK: A dose

    @Test fun quickIntake() = sheet("quick-intake") { MedicationQuickIntakeSheet(it.medicationsStore, it.injectionSitePrefsStore, onDismiss = {}) }

    @Test fun quickIntakeEnd() = sheet("quick-intake-end", { show("meds.quick.freelog") }) { MedicationQuickIntakeSheet(it.medicationsStore, it.injectionSitePrefsStore, onDismiss = {}) }

    @Test fun quickIntakeConfirm() = sheet("quick-intake-confirm", {
        tap("meds.quick.chooser.row.nap")
        waitForTag("meds.quick.commit")
    }) { MedicationQuickIntakeSheet(it.medicationsStore, it.injectionSitePrefsStore, onDismiss = {}) }

    @Test fun quickIntakeEmpty() = sheet("quick-intake-empty", mode = MedicationsWorld.Mode.empty) { MedicationQuickIntakeSheet(it.medicationsStore, it.injectionSitePrefsStore, onDismiss = {}) }

    @Test fun siteOfADose() = sheet("dose-site", { waitForTag("meds.quick.site.skip") }) { container ->
        container.medicationsStore.medications.firstOrNull { it.id == "tru" }?.let { IntakeSiteCaptureSheet(container.medicationsStore, container.injectionSitePrefsStore, it) {} } ?: HLSheetScaffold("") {}
    }

    private fun sheet(
        name: String,
        before: ComposeContentTestRule.() -> Unit = {},
        mode: MedicationsWorld.Mode = MedicationsWorld.Mode.journals,
        content: @Composable (AppContainer) -> Unit,
    ) {
        val container = open(mode).container
        capture(name, before = {
            waitFor { container.medicationsStore.hasLoadedMedications && !container.medicationsStore.isLoading }
            before()
        }) {
            MedicationsTab(container)
            if (container.medicationsStore.hasLoadedMedications) Sheet(true, {}) { content(container) }
        }
    }

    @Test
    fun allowedSites() {
        val container = open().container
        capture("settings-injection-sites", before = { show("settings.injectionSites.toggle.thigh_left") }) { SettingsInjectionSitesScreen(container.injectionSitePrefsStore, onBack = {}) }
    }
}
