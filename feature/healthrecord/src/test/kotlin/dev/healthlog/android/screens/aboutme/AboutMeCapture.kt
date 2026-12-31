package dev.healthlog.android.screens.aboutme

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.scrollToText
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.touch
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** About me, and the answers about smoking, alcohol and shift work behind it. */
class AboutMeCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.aboutMe

    /** The rows whose answers come one by one: what arrives above a row pushes it away again. */
    private fun ComposeContentTestRule.waitForAll(world: HealthRecordWorld) {
        waitFor { world.container.settingsStore.profile != null && world.container.diabetesStore.hasDiabetes == true }
        waitForTag("aboutMe.injectionSitesRow")
    }

    @Test
    fun filled() {
        val screen = page("about-me", route) { world ->
            waitFor { world.container.settingsStore.profile != null }
            waitForTag("aboutMe.injectionSitesRow")
        }
        assertTrue(screen.elements.any { it.id == "aboutMe.screen" })
        val histories = screen.elements.mapNotNull { it.id }.filter { it.startsWith("more.row.") }
        assertEquals("the journal is no answer about oneself", listOf("more.row.allergies", "more.row.family_history"), histories)
    }

    @Test
    fun filledEnd() {
        page("about-me-end", route) { world ->
            waitForAll(world)
            show("aboutMe.diabetesToggle")
        }
    }

    @Test
    fun lifeCircumstancesRow() {
        page("about-me-life", route) { world ->
            waitForAll(world)
            show("aboutMe.row.lifeCircumstances")
        }
    }

    @Test
    fun insurer() {
        page("about-me-insurer", route) { world ->
            waitForAll(world)
            scrollToText("Musterkasse")
        }
    }

    @Test
    fun withoutAnswers() {
        page("about-me-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { world -> waitFor { world.container.diabetesStore.hasDiabetes == false } }
    }

    @Test
    fun anamnesis() {
        page("anamnesis", route) { world ->
            waitForAll(world)
            tap("aboutMe.row.anamnesis")
            waitForTag("anamnesis.state.recorded.SMOKING_STATUS")
        }
    }

    @Test
    fun anamnesisHistory() {
        page("anamnesis-history", route) {
            tap("aboutMe.row.anamnesis")
            tap("anamnesis.history.SMOKING_STATUS")
        }
    }

    @Test
    fun anamnesisFailed() {
        page("anamnesis-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) {
            tap("aboutMe.row.anamnesis")
            waitForTag("anamnesis.loadFailed")
        }
    }

    @Test
    fun `every door of the page leads where it says`() {
        val world = HealthRecordWorld()
        page("about-me-doors", route, world) {
            waitForTag("aboutMe.injectionSitesRow")
            tap("aboutMe.body.editInProfile")
            touch("aboutMe.injectionSitesRow")
            assertEquals(listOf("profile", "injectionSites"), world.opened)
            tap("aboutMe.row.lifeCircumstances")
            waitForTag("life.screen")
            // The page stands before its answers have come.
            waitForTag("life.section.tobacco.header")
        }
    }

    @Test
    fun emergencyProfile() {
        page("about-me-emergency", route) { world ->
            waitForAll(world)
            show("aboutMe.emergencyProfile.edit")
        }
    }

    @Test
    fun emergencyProfileEmpty() {
        page("about-me-emergency-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { show("aboutMe.emergencyProfile.edit") }
    }

    @Test
    fun emergencyProfileFailed() {
        val world = HealthRecordWorld().apply { overrides["GET /api/anamnesis/emergency"] = 500 to """{"data":null,"error":"down"}""" }
        page("about-me-emergency-failed", route, world) { show("aboutMe.emergencyProfile.retry") }
    }

    @Test
    fun emergencyProfileEdit() {
        page("emergency-profile-edit", route) { world ->
            waitForAll(world)
            tap("aboutMe.emergencyProfile.edit")
            waitForTag("hl.sheet.confirm")
        }
    }
}
