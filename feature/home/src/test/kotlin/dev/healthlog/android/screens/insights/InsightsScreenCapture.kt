package dev.healthlog.android.screens.insights

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.settings.sub.SettingsInsightsCustomizationScreen
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The insights in their states, without an AI: no text of a model stands anywhere. */
class InsightsScreenCapture(variant: CaptureVariant) : HomeCapture(variant) {
    private fun page(name: String, world: HomeWorld = insightsWorld(), before: ComposeContentTestRule.(HomeWorld) -> Unit = {}) =
        screen(name, world, content = { InsightsStack(it.container) }) { shown ->
            if (shown.mode != HomeWorld.Mode.silent) {
                val area = shown.container.overview
                waitFor { area.derivedInsightsStore.let { !it.isLoading } && area.clinicalSignalsStore.hasSettledOnce && !area.dashboardStore.isLoading && !area.correlationsDiscoveryStore.isLoading }
                settle()
            }
            before(shown)
        }

    private fun ComposeContentTestRule.show(tag: String) {
        waitForTag(tag)
        settle()
        onNodeWithTag(tag).performScrollTo()
        settle()
    }

    @Test
    fun overview() = page("insights-overview") { waitForTag("insights.scoreHead") }

    @Test
    fun cards() = page("insights-overview-cards") { show("insights.scoreCards") }

    @Test
    fun vitals() = page("insights-overview-vitals") { show("insights.vitals") }

    @Test
    fun correlations() = page("insights-overview-correlations") {
        show("insights.correlations.discovery.disclosure")
        onNodeWithTag("insights.correlations.discovery.disclosure").performClick()
        settle()
    }

    @Test
    fun empty() = page("insights-overview-empty", insightsWorld(HomeWorld.Mode.empty))

    @Test
    fun loading() = page("insights-overview-loading", insightsWorld(HomeWorld.Mode.silent))

    @Test
    fun error() = page("insights-overview-error", insightsWorld(HomeWorld.Mode.broken))

    /** The connection went after the first answer: what was read stands. */
    @Test
    fun offline() = page("insights-overview-offline") { world ->
        waitForTag("insights.scoreHead")
        world.goOffline()
        runBlocking { world.container.overview.derivedInsightsStore.refresh() }
        settle()
    }

    /** The history of the readiness, over the page. */
    @Test
    fun scoreTimeline() = page("insights-score-timeline") {
        show("insights.scoreCard.READINESS")
        onNodeWithTag("insights.scoreCard.READINESS").performClick()
        waitForTag("insights.scoreTimeline.READINESS")
        settle()
    }

    /** A score that keeps the older page. */
    @Test
    fun scoreDetail() = page("insights-score-detail") {
        show("insights.scoreCard.RECOVERY_SCORE")
        onNodeWithTag("insights.scoreCard.RECOVERY_SCORE").performClick()
        waitForTag("insights.scoreSheet.RECOVERY_SCORE")
        settle()
    }

    /** Sections and the pages of the strip, from the settings. */
    @Test
    fun customization() = screen("insights-customization", insightsWorld(), content = { SettingsInsightsCustomizationScreen(it.container, onBack = {}) }) { world ->
        waitFor { !world.container.overview.insightsLayoutStore.isLoading }
        settle()
    }
}
