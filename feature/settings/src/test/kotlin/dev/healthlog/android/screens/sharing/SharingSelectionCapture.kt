package dev.healthlog.android.screens.sharing

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.screens.doctorreport.HealthExportDisclaimerCard
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

internal object SharingSelection {
    fun profile(container: AppContainer) = ReportSelectionStore(ServerCapabilitiesRepository(container.api), ReportSelectionRepository(container.api))
}

/** What goes into a report, as the server offers and names it. The page around it is not here yet. */
class SharingSelectionCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private val offered = """{"share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,"groups":[],"leaves":["WEIGHT","BLOOD_PRESSURE_SYS","LAB_RESULTS","MEDICATION_LIST","SLEEP_DIARY_EXTENDED","NEW_PART"],"labels":{"SLEEP_DIARY_EXTENDED":"Ausführliches Schlaftagebuch mit allen Nächten des Zeitraums"}}}"""
    private val saved = """{"profile":{"v":2,"leaves":["WEIGHT","LAB_RESULTS","OLD_PART"],"format":"pdf","rangeDays":90,"includeCharts":true}}"""

    private fun store(capabilities: String?, profile: String = """{"profile":null}""", load: Boolean = true): UnifiedSharingStore {
        val answers = SettingsWorld.account + listOfNotNull(capabilities?.let { "GET /api/meta/capabilities" to it }, "GET /api/auth/me/report-selection" to profile)
        return UnifiedSharingStore(SharingSelection.profile(SettingsWorld(answers).container), UnifiedSharingStore.OutputForm.pdf).also { if (load) runBlocking { it.load() } }
    }

    private fun section(name: String, store: UnifiedSharingStore, before: ComposeContentTestRule.() -> Unit = {}) = capture(name, before = before) {
        HLPage {
            UnifiedSharingSelectionSection(store)
            HealthExportDisclaimerCard {}
        }
    }

    @Test fun nothingChosen() {
        section("sharing-selection", store(offered))
    }

    /** What is gone since the last time is named; what the server names itself reads in its words. */
    @Test fun open() {
        val store = store(offered, saved)
        section("sharing-selection-open", store) { onNodeWithTag("sharing.unified.disclose").performScrollTo().performClick() }
        assertEquals(listOf("WEIGHT", "LAB_RESULTS"), store.chosen.toList())
    }

    @Test fun everything() {
        section("sharing-selection-all", store(offered)) { onNodeWithTag("sharing.unified.selectAll").performScrollTo().performClick() }
    }

    /** A form that cannot carry a part takes it away and says which. */
    @Test fun dropped() {
        val store = store(offered.replace("\"WEIGHT\"", "\"WEIGHT\",\"INSURANCE\""), saved.replace("LAB_RESULTS", "INSURANCE"))
        section("sharing-selection-dropped", store) { runOnIdle { store.setOutputForm(UnifiedSharingStore.OutputForm.link) } }
    }

    @Test fun failed() {
        section("sharing-selection-failed", store(capabilities = null))
    }

    @Test fun olderServer() {
        section("sharing-selection-older-server", store("""{"share":{"supported":true,"selectionVersion":1,"groups":[],"leaves":[]}}"""))
    }

    @Test fun loading() {
        section("sharing-selection-loading", store(offered, load = false))
    }
}
