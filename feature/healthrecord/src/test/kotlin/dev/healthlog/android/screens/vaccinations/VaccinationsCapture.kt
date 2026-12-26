package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Assert.assertTrue
import org.junit.Test

/** The doses, one dose and the form. */
class VaccinationsCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.vaccinations

    @Test
    fun doses() {
        page("vaccinations", route) { waitForTag("vaccinations.list.row") }
    }

    @Test
    fun dosesEmpty() {
        page("vaccinations-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("vaccinations.empty") }
    }

    @Test
    fun dosesFailed() {
        page("vaccinations-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { world -> waitFor { world.container.vaccinationsStore.lastError != null } }
    }

    @Test
    fun dose() {
        page("vaccination", route) {
            tap("vaccinations.list.row")
            waitForTag("vaccinations.detail.facts")
        }
    }

    @Test
    fun doseNew() {
        page("vaccination-new", route) {
            waitForTag("vaccinations.list.row")
            press("vaccinations.toolbar.add")
            waitForTag("vaccinations.sheet")
        }
    }

    @Test
    fun doseEdit() {
        val screen = page("vaccination-edit", route) {
            tap("vaccinations.list.row")
            press("vaccinations.detail.menu")
            press("vaccinations.detail.edit")
            // The dose says where it was given, so the rest stands open.
            show("vaccinations.field.site")
        }
        assertTrue("the row of the address book gets the doctor of the dose", screen.texts.any { "Dr. Beispiel" in it.text })
    }

    @Test
    fun vaccines() {
        page("vaccination-vaccines", route) {
            waitForTag("vaccinations.list.row")
            press("vaccinations.toolbar.add")
            tap("vaccinations.field.vaccine")
            waitForText("Reiseimpfung")
        }
    }
}
