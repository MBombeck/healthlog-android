package dev.healthlog.android.screens.illness

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.push
import dev.healthlog.android.screens.scrollToText
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.tapSpoken
import dev.healthlog.android.screens.touch
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForSpoken
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.localized
import org.junit.Test

/** The journal of illnesses in every state, one episode, its days and its symptoms. */
class IllnessCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.illness

    @Test
    fun journal() {
        page("illness", route) { waitForSpoken("Erkältung") }
    }

    @Test
    fun journalEmpty() {
        page("illness-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("illness.empty.add") }
    }

    @Test
    fun journalFailed() {
        page("illness-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { world -> waitFor { world.container.illnessStore.lastError != null } }
    }

    @Test
    fun journalOff() {
        page("illness-off", route, HealthRecordWorld(HealthRecordWorld.Mode.off)) { waitForTag("illness.optIn.enable") }
    }

    @Test
    fun episodeNew() {
        page("illness-new", route) {
            waitForSpoken("Erkältung")
            press("illness.toolbar.add")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun insights() {
        page("illness-insights", route) { world ->
            waitForSpoken("Erkältung")
            press("illness.toolbar.more")
            press("illness.toolbar.insights")
            waitFor { world.container.illnessStore.insights != null }
        }
    }

    @Test
    fun episode() {
        page("illness-episode", route) { world ->
            tapSpoken("Erkältung")
            waitFor { world.container.illnessStore.correlation != null }
        }
    }

    @Test
    fun episodeSymptoms() {
        page("illness-episode-symptoms", route) {
            tapSpoken("Erkältung")
            show("symptoms.add")
        }
    }

    @Test
    fun episodeEnd() {
        page("illness-episode-end", route) { world ->
            tapSpoken("Erkältung")
            waitFor { world.container.illnessStore.correlation != null }
            waitForText("Naproxen")
            scrollToText("Hausarzt")
        }
    }

    @Test
    fun dayLog() {
        page("illness-log-day", route) {
            tapSpoken("Erkältung")
            tap("illness.detail.logDay")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun symptomNew() {
        page("symptom-new", route) {
            tapSpoken("Erkältung")
            tap("symptoms.add")
            tap("symptoms.chip.headache")
            touch("symptoms.chip.coughing")
        }
    }

    /** The same page from the home page, without an episode. */
    private fun quickEntry(name: String, world: HealthRecordWorld, tag: String) {
        page(name, route, world) {
            push(world, PushedPage { SymptomQuickEntryPage(world.container, onBack = { world.container.appRouter.morePath.pop() }) })
            waitForTag(tag)
        }
    }

    @Test
    fun quickEntry() = quickEntry("symptom-quick", HealthRecordWorld(), "symptoms.edit.symptom")

    @Test
    fun quickEntryWithoutSymptoms() = quickEntry("symptom-quick-none", HealthRecordWorld(HealthRecordWorld.Mode.empty), "symptoms.quick.none")

    @Test
    fun quickEntryOff() = quickEntry("symptom-quick-off", HealthRecordWorld(HealthRecordWorld.Mode.off), "symptoms.quick.disabled")

    @Test
    fun symptomEdit() {
        page("symptom-edit", route) {
            tapSpoken("Erkältung")
            tap("symptoms.row.event-1")
            waitForTag("symptoms.edit.note")
        }
    }

    private fun manage(name: String, world: HealthRecordWorld = HealthRecordWorld(), before: ComposeContentTestRule.() -> Unit) {
        page(name, route, world) {
            push(world, PushedPage { SymptomManagementScreen(world.container, onBack = { world.container.appRouter.morePath.pop() }) })
            before()
        }
    }

    @Test
    fun ownSymptoms() = manage("symptoms-manage") { waitForTag("symptoms.manage.row.aura") }

    @Test
    fun ownSymptomsHidden() = manage("symptoms-manage-end") { show("symptoms.manage.row.old") }

    @Test
    fun ownSymptomsFailed() = manage("symptoms-manage-failed", HealthRecordWorld(HealthRecordWorld.Mode.broken)) { waitForText(localized("symptoms.loadFailed")) }

    @Test
    fun ownSymptomNew() = manage("symptom-define") {
        tap("symptoms.manage.add")
        waitForTag("symptoms.manage.name")
    }
}
