package dev.healthlog.android.screens.insights

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.screens.insights.sub.ScoreDetailPage
import dev.healthlog.android.screens.settings.sub.SettingsInsightsCustomizationScreen
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking

/** It comes with a read of its own, half a second after the page. */
private const val LAST_PILL = "insights.tabStrip.pill.medications"

/** The insights in their states. Without an AI no text of a model stands anywhere; the briefing has an account with one. */
class InsightsScreenCapture(variant: CaptureVariant) : HomeCapture(variant) {
    private fun page(name: String, world: HomeWorld = insightsWorld(), before: ComposeContentTestRule.(HomeWorld) -> Unit = {}) =
        screen(name, world, content = { InsightsStack(it.container) }) { shown ->
            if (shown.mode != HomeWorld.Mode.silent) {
                val area = shown.container.overview
                waitFor { area.derivedInsightsStore.let { !it.isLoading } && area.clinicalSignalsStore.hasSettledOnce && !area.dashboardStore.isLoading && !area.correlationsDiscoveryStore.isLoading }
                if (shown.mode != HomeWorld.Mode.empty && shown.mode != HomeWorld.Mode.broken) waitForTag(LAST_PILL)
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

    private fun world(mode: HomeWorld.Mode = HomeWorld.Mode.asks, first: (String, String) -> String?) = HomeWorld(mode) { path, query -> first(path, query) ?: InsightsAnswers.of(path, query) }

    /** The server still works the scores out. It is asked again, and that answer does not come while the page is looked at. */
    @Test
    fun preparing() {
        val asked = AtomicInteger()
        val preparing = """{"metrics":{"READINESS":{"metric":"READINESS","status":"insufficient","value":null,"coverage":{"requiredInputs":2,"presentInputs":0,"historyDays":0,"missing":[]},"confidence":null,
            "provenance":{"inputs":[],"source":"DAY","windowDays":30,"computedAt":"2026-11-30T06:00:00Z"},"reason":null,"revalidating":true}}}"""
        val world = world { path, _ ->
            if (path == "/api/insights/derived/batch" && asked.incrementAndGet() > 1) CountDownLatch(1).await()
            when (path) {
                "/api/insights/derived/batch" -> preparing
                "/api/analytics" -> """{"summaries":{}}"""
                "/api/dashboard/snapshot" -> """{"briefingStale":false,"briefingState":"none","healthScore":null,"scoreRings":[]}"""
                else -> null
            }
        }
        screen("insights-overview-preparing", world, content = { InsightsStack(it.container) }) {
            waitForTag("insights.overview.derived.preparing")
            waitForTag(LAST_PILL)
            settle()
        }
    }

    /** A relationship set aside before, and a statement that could not be saved. */
    @Test
    fun correlationNotSaved() = page(
        "insights-overview-correlation-not-saved",
        world { path, query ->
            if (path != "/api/insights/correlations") null
            else InsightsAnswers.of(path, query)?.replace(""""patternId":"p1","canonicalKey":"a","dismissed":false""", """"patternId":"p1","canonicalKey":"a","dismissed":true""")
        }.apply { writeStatus = 500 },
    ) {
        show("insights.correlations.discovery.disclosure")
        onNodeWithTag("insights.correlations.discovery.disclosure").performClick()
        show("insights.correlations.discovery.followUp")
        onNodeWithTag("insights.correlations.discovery.followUp").performSemanticsAction(SemanticsActions.OnClick)
        show("insights.correlations.discovery.relevance")
        onNodeWithTag("insights.correlations.discovery.relevance").performSemanticsAction(SemanticsActions.OnClick)
        show("insights.correlations.discovery.actionError")
        show("insights.correlations.discovery.dismissedToggle")
    }

    @Test
    fun cycle() = page("insights-overview-cycle", world { path, _ ->
        when (path) {
            "/api/cycle/calendar" -> InsightsAnswers.CYCLE
            "/api/cycle/cycles" -> """{"cycles":[]}"""
            "/api/cycle/profile" -> """{"goal":"GENERAL_HEALTH","cycleTrackingEnabled":true,"rawChartMode":false,"predictionEnabled":true}"""
            else -> null
        }
    }) {
        show("insights.overview.cycleTile")
        val order = onAllNodes(hasTestTag("insights.overview.cycleTile") or hasTestTag("insights.clinicalSignals.breathing") or hasTestTag("insights.correlations.discovery")).fetchSemanticsNodes()
        assertEquals("the relationships stand below every section", "insights.correlations.discovery", order.maxBy { it.positionInRoot.y }.config[SemanticsProperties.TestTag])
    }

    /** A day the server has nothing of. */
    @Test
    fun scoreDayWithoutParts() = page("insights-score-timeline-no-factors", world { path, query -> if (path == "/api/insights/derived" && "day=2026-11-29" in query) "null" else null }) {
        show("insights.scoreCard.READINESS")
        onNodeWithTag("insights.scoreCard.READINESS").performClick()
        waitForTag("insights.scoreTimeline.READINESS")
        settle()
        onNodeWithTag("insights.scoreTimeline.day.previous").performClick()
        waitForTag("insights.scoreTimeline.noFactors")
    }

    /** The page of a server before the history of the scores: its words, its parts and its course. */
    @Test
    fun scoreDetailOlder() = screen("insights-score-detail-older", insightsWorld(), content = { world ->
        val score = world.container.overview.derivedInsightsStore.metrics.firstOrNull { it.metric == "READINESS" }
        LaunchedEffect(Unit) { world.container.overview.derivedInsightsStore.load() }
        if (score != null) {
            val words = DerivedMetricDTO.Assessment("Du bist gut erholt. Deine Herzratenvariabilität liegt über deinem Mittel, der Schlaf war etwas kürzer.")
            HLSheetScaffold(InsightsDerivedCopy.title("READINESS")) {
                ScoreDetailPage(ScoreDetailModel.derived(score, assessment = words), MedicalSourceTopic.DerivedScore("READINESS"), onSelect = {})
            }
        }
    }) {
        waitForTag("insights.scoreSheet.READINESS")
        show("insights.scoreSheet.course")
    }

    private fun healthScore(name: String, detail: (String) -> String = { it }, before: ComposeContentTestRule.() -> Unit) = page(
        name, world { path, query -> if (path == "/api/insights/derived" && "metric=HEALTH_SCORE" in query) InsightsAnswers.of(path, query)?.let(detail) else null },
    ) {
        show("insights.scoreCard.HEALTH_SCORE")
        onNodeWithTag("insights.scoreCard.HEALTH_SCORE").performClick()
        waitForTag("insights.scoreTimeline.HEALTH_SCORE")
        settle()
        before()
    }

    /** A part held back after a self-check: the way to help stands where the part would. */
    @Test
    fun healthScoreWithheld() = healthScore("insights-health-score-withheld", { it.replace(""""withheld":[]""", """"withheld":["WELLBEING"]""") }) {
        show("insights.healthScoreSheet.crisisSupport")
    }

    private fun ComposeContentTestRule.openMethod() {
        show("insights.scoreTimeline.method")
        onNodeWithTag("insights.scoreTimeline.method").performSemanticsAction(SemanticsActions.OnClick)
        show("insights.healthScoreSheet.settings")
    }

    /** How the score is made up. What counts is set on a page over it inside the sheet, and back leads to the page it was opened from. */
    @Test
    fun healthScoreMethod() = healthScore("insights-health-score-method") {
        openMethod()
        onNodeWithTag("insights.healthScoreSheet.settings").performClick()
        waitForText("health score")
        settle()
        onAllNodes(hasContentDescription(localized("Back")) and hasClickAction()).onLast().performClick()
        waitFor { onAllNodesWithText("health score").fetchSemanticsNodes().isEmpty() }
        onNodeWithTag("insights.healthScoreSheet.settings").assertExists("back in the sheet, on the page before")
    }

    /** The scores a person can hide on this phone. */
    @Test
    fun customizationScores() = screen("insights-customization-scores", insightsWorld(), content = { SettingsInsightsCustomizationScreen(it.container, onBack = {}) }) { world ->
        runBlocking { world.container.overview.derivedInsightsStore.load() }
        waitFor { !world.container.overview.insightsLayoutStore.isLoading }
        show("settings.insights.scoreCard.FITNESS_AGE")
    }

    /** Sections and the pages of the strip, from the settings. */
    @Test
    fun customization() = screen("insights-customization", insightsWorld(), content = { SettingsInsightsCustomizationScreen(it.container, onBack = {}) }) { world ->
        waitFor { !world.container.overview.insightsLayoutStore.isLoading }
        settle()
    }
}
