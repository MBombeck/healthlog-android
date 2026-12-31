package dev.healthlog.android.screens.vaccinations

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.push
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.tapText
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The doses, one dose and the form. */
class VaccinationsCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.vaccinations

    @After
    fun forget() = ServerFeatureKeys.record(emptyList())

    /** The world names its server when it is made, and that one lists nothing. */
    private fun worldThatGroups() = HealthRecordWorld().also { ServerFeatureKeys.record(listOf(ServerFeatureKey.vaccinationsGroupBy.rawValue)) }

    @Test
    fun doses() {
        page("vaccinations", route) { waitForTag("vaccinations.list.row") }
    }

    @Test
    fun dosesByVaccine() {
        page("vaccinations-by-vaccine", route, worldThatGroups()) { waitForTag("vaccinations.list.row") }
    }

    @Test
    fun dosesMenu() {
        page("vaccinations-menu", route, worldThatGroups()) {
            waitForTag("vaccinations.list.row")
            press("vaccinations.settings")
            waitForTag("vaccinations.settings.byDate")
        }
    }

    /** The choice in the menu goes to the account, and the list follows it. */
    @Test
    fun dosesByDateFromTheMenu() {
        val world = worldThatGroups()
        var chosen = "category"
        world.handler = { method, path, sent ->
            if (path != "/api/settings/module-list-layout") {
                null
            } else {
                if (method == "PUT") chosen = if ("none" in sent) "none" else "category"
                200 to """{"data":{"version":1,"lists":{"vaccinations":{"groupBy":"$chosen"}}},"error":null}"""
            }
        }
        page("vaccinations-by-date", route, world) {
            waitForTag("vaccinations.list.row")
            press("vaccinations.settings")
            waitForTag("vaccinations.settings.byDate")
            press("vaccinations.settings.byDate")
            waitFor { world.container.vaccinationsStore.isByVaccine == false && chosen == "none" }
        }
        assertEquals(
            """{"version":1,"list":"vaccinations","groupBy":"none"}""",
            world.asked.last { it.method == "PUT" && it.path == "/api/settings/module-list-layout" }.body,
        )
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

    /** A planned booster, and the pages of the vault filed with the dose. */
    @Test
    fun doseFollowUp() {
        page("vaccination-follow-up", route) {
            tap("vaccinations.list.row")
            show("vaccinations.detail.documents")
        }
    }

    @Test
    fun doseDocumentsAndBooster() {
        page("vaccination-edit-end", route) {
            waitForTag("vaccinations.list.row")
            press("vaccinations.toolbar.add")
            tap("vaccinations.field.vaccine")
            tapText(checkNotNull(VaccineCatalog.name("fsme")))
            tap("vaccinations.field.booster")
            show("vaccinations.documents.upload")
        }
    }

    private fun ownVaccines(name: String, world: HealthRecordWorld, before: ComposeContentTestRule.() -> Unit) {
        page(name, route, world) {
            val store = world.container.vaccinationsStore
            push(world, PushedPage { HLNavigationPage(onBack = {}, title = localizedString("vaccinations.custom.title")) { CustomVaccinesScreen(store, VaccinationPermissions.owner) } })
            before()
        }
    }

    @Test
    fun ownVaccines() = ownVaccines("vaccination-own", HealthRecordWorld()) { waitForTag("vaccinations.custom.row") }

    @Test
    fun ownVaccinesEmpty() = ownVaccines("vaccination-own-empty", HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("vaccinations.custom.empty.add") }

    @Test
    fun ownVaccineEdit() = ownVaccines("vaccination-own-edit", HealthRecordWorld()) {
        tap("vaccinations.custom.row")
        waitForTag("vaccinations.custom.sheet")
    }
}
