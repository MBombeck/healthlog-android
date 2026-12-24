package dev.healthlog.android.screens.records

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.tapSpoken
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForSpoken
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Test

/** The allergies and the family history in every state, and their forms. They are reached from About me. */
class RecordsCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private fun allergies(name: String, world: HealthRecordWorld = HealthRecordWorld(), before: ComposeContentTestRule.(HealthRecordWorld) -> Unit) =
        page(name, MoreRoute.aboutMe, world) {
            tap("more.row.allergies")
            before(it)
        }

    private fun family(name: String, world: HealthRecordWorld = HealthRecordWorld(), before: ComposeContentTestRule.(HealthRecordWorld) -> Unit) =
        page(name, MoreRoute.aboutMe, world) {
            tap("more.row.family_history")
            before(it)
        }

    @Test
    fun allergies() {
        allergies("allergies") { waitForSpoken("Penicillin") }
    }

    @Test
    fun allergiesEmpty() {
        allergies("allergies-empty", HealthRecordWorld(HealthRecordWorld.Mode.empty)) { world -> waitFor { !world.container.allergiesStore.isLoading } }
    }

    @Test
    fun allergiesFailed() {
        allergies("allergies-failed", HealthRecordWorld(HealthRecordWorld.Mode.broken)) { world -> waitFor { world.container.allergiesStore.lastError != null } }
    }

    @Test
    fun allergiesLoading() {
        allergies("allergies-loading", HealthRecordWorld(HealthRecordWorld.Mode.silent)) { world -> waitFor { world.container.allergiesStore.isLoading } }
    }

    @Test
    fun allergyNew() {
        allergies("allergy-new") {
            waitForSpoken("Penicillin")
            press("allergies.toolbar.add")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun allergyEdit() {
        allergies("allergy-edit") {
            tapSpoken("Penicillin")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun family() {
        family("family-history") { world -> waitFor { world.container.familyHistoryStore.records.size == 2 } }
    }

    @Test
    fun familyEmpty() {
        family("family-history-empty", HealthRecordWorld(HealthRecordWorld.Mode.empty)) { world -> waitFor { !world.container.familyHistoryStore.isLoading } }
    }

    @Test
    fun familyEdit() {
        family("family-history-edit") {
            tapSpoken("Bluthochdruck")
            waitForTag("hl.sheet.confirm")
        }
    }
}
