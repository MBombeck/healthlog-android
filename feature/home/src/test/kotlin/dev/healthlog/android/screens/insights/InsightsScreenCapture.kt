package dev.healthlog.android.screens.insights

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.settings.sub.SettingsInsightsCustomizationScreen
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The insights in their states. Without an AI no text of a model stands anywhere; the briefing has an account with one. */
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

    private fun timelinePage(name: String, row: String, shown: String) = page(name) {
        show("insights.scoreCard.READINESS")
        onNodeWithTag("insights.scoreCard.READINESS").performClick()
        show(row)
        // The period floats over the foot of the page, where the row stands now.
        onNodeWithTag(row).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(shown)
        settle()
    }

    /** How the score is made up, and by which standard. */
    @Test
    fun scoreMethod() = timelinePage("insights-score-method", "insights.scoreTimeline.method", "insights.scoreTimeline.methodPage")

    @Test
    fun scoreValues() = timelinePage("insights-score-values", "insights.scoreTimeline.allValues", "insights.scoreTimeline.values")

    /** A relationship with its numbers and the ways to its two metrics. */
    @Test
    fun correlationDetail() = page("insights-overview-correlation-detail") {
        show("insights.correlations.discovery.disclosure")
        onNodeWithTag("insights.correlations.discovery.disclosure").performClick()
        waitForTag("insights.correlations.discovery.followUp")
        settle()
        onAllNodesWithTag("insights.correlations.discovery.followUp")[0].performScrollTo().performClick()
        show("insights.correlations.detail.stats")
    }

    /** A score that keeps the older page. */
    @Test
    fun scoreDetail() = page("insights-score-detail") {
        show("insights.scoreCard.RECOVERY_SCORE")
        onNodeWithTag("insights.scoreCard.RECOVERY_SCORE").performClick()
        waitForTag("insights.scoreSheet.RECOVERY_SCORE")
        settle()
    }

    /** An account with a provider, agreed to on this phone, and what the server has of the briefing. */
    private fun briefing(name: String, answer: String) = page(
        name,
        HomeWorld { path, query ->
            when (path) {
                "/api/auth/me" -> """{"id":"user-1","modules":{},"ai":{"capabilities":{"briefing":{"available":true,"reason":null,"onDeviceAllowed":false}}}}"""
                "/api/user/ai-provider" -> """{"provider":"OPENAI","aiAvailable":true}"""
                "/api/insights/generate" -> answer
                else -> InsightsAnswers.of(path, query)
            }
        }.also { world ->
            runBlocking {
                world.container.moduleGate.load()
                world.container.aiProviderStore.load()
            }
            world.container.aiConsentStore.grant(`for` = AIProvider.openai)
        },
    ) {
        waitForTag("insights.scoreHead")
        show(if ("paragraph" in answer) "insights.overview.generalHealthReport" else "insights.overview.dailyBriefing.empty")
    }

    @Test
    fun briefing() = briefing(
        "insights-overview-briefing",
        """{"hasProvider":true,"cached":true,"insights":{"summary":"","recommendations":[],"citations":[],"warnings":[],"provider":"openai",
            "dailyBriefing":{"paragraph":"Dein Blutdruck liegt diese Woche bei 128/82 mmHg und damit nah an deinem Mittel. Der Ruhepuls ist mit 64 Schlägen unverändert.","keyFindings":[]}}}""",
    )

    @Test
    fun noBriefingYet() = briefing("insights-overview-briefing-none", """{"hasProvider":true,"cached":false,"insights":null}""")

    /** The check for made-up numbers held it back. */
    @Test
    fun briefingWithheld() = briefing("insights-overview-briefing-withheld", """{"hasProvider":true,"cached":false,"insights":null,"briefingOmittedReason":"ungrounded"}""")

    @Test
    fun briefingFailed() = briefing("insights-overview-briefing-failed", """{"hasProvider":true,"cached":false,"insights":null,"generationFailed":true,"generationFailureClass":"timeout"}""")

    /** What a watch raised by itself. */
    /** The coach waits for a consent: the way back to it, and the way to be left alone. */
    @Test
    fun coachReengage() = page("insights-coach-reengage", coachWorld(available = false)) { show("InsightsScreen.coachReengageCard") }

    /** What the coach proposed to measure stands on the overview until it is answered. */
    @Test
    fun coachSuggestion() = page(
        "insights-coach-suggestion",
        coachWorld(available = true).also {
            it.container.overview.coachCadenceSuggestionsStore.present(
                CoachCadenceSuggestion(id = "weight-daily", cadenceId = "weight-daily", measurementType = "WEIGHT", label = "coach.reminderSuggestion.cadence.weightDaily"),
            )
        },
    ) { show("coach.cadenceSuggestion.card") }

    private fun coachWorld(available: Boolean) = HomeWorld { path, query ->
        val reason = if (available) "null" else "\"consent_required\""
        when (path) {
            "/api/auth/me" -> """{"id":"user-1","modules":{"coach":true},"ai":{"capabilities":{"coach":{"available":$available,"reason":$reason,"onDeviceAllowed":false}}}}"""
            "/api/user/ai-provider" -> """{"provider":"OPENAI","aiAvailable":true}"""
            else -> InsightsAnswers.of(path, query)
        }
    }.also { world ->
        runBlocking {
            world.container.moduleGate.load()
            world.container.aiProviderStore.load()
        }
        if (available) world.container.aiConsentStore.grant(`for` = AIProvider.openai)
    }

    @Test
    fun notices() = page(
        "insights-overview-notices",
        HomeWorld { path, query ->
            if (path == "/api/insights/rhythm-events") {
                """{"hasEvents":true,"events":[{"id":"e1","type":"HYPERTENSION_EVENT","classification":"FIRED","occurredAt":"2026-11-28T07:12:00.000Z","source":"APPLE_HEALTH","deviceType":"Apple Watch"},
                    {"id":"e2","type":"IRREGULAR_RHYTHM_NOTIFICATION","classification":"IRREGULAR","occurredAt":"2026-11-20T21:40:00.000Z","source":"APPLE_HEALTH","deviceType":null}]}"""
            } else {
                InsightsAnswers.of(path, query)
            }
        },
    ) { show("insights.rhythmEvents") }

    /** Sections and the pages of the strip, from the settings. */
    @Test
    fun customization() = screen("insights-customization", insightsWorld(), content = { SettingsInsightsCustomizationScreen(it.container, onBack = {}) }) { world ->
        waitFor { !world.container.overview.insightsLayoutStore.isLoading }
        settle()
    }
}
