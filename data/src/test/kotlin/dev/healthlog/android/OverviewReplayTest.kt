package dev.healthlog.android

import dev.healthlog.android.models.CoachAboutMeAdoptWrite
import dev.healthlog.android.models.CoachAboutMeDismissWrite
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.models.CoachAboutMeWrite
import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.SavedReportProfile
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.repositories.AchievementsRepository
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.repositories.ClinicalSignalsRepository
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.CoachCadenceSuggestionsRepository
import dev.healthlog.android.repositories.CoachConversationHistoryRepository
import dev.healthlog.android.repositories.CoachFactsRepository
import dev.healthlog.android.repositories.ConsentReceiptRepository
import dev.healthlog.android.repositories.CorrelationsDiscoveryRepository
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.repositories.DismissedHintsRepository
import dev.healthlog.android.repositories.EcgRepository
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.repositories.InsightsLayoutRepository
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.repositories.IntradayVitalRepository
import dev.healthlog.android.repositories.NarrativeRepository
import dev.healthlog.android.repositories.PatternsRepository
import dev.healthlog.android.repositories.PersonalRecordsRepository
import dev.healthlog.android.repositories.RecoveryInsightsRepository
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.RhythmEventsRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.ShareLinkRepository
import dev.healthlog.android.repositories.SleepInsightsRepository
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.repositories.generateBriefing
import dev.healthlog.android.repositories.readBriefing
import dev.healthlog.android.services.DoctorReportService
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.ai.CoachScopeWire
import dev.healthlog.android.services.ai.CoachServerService
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The flows of `tools/overview`: the same requests as iOS, and every field of
 * every answer read the same way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewReplayTest : ReplayTest() {
    private val key = IdempotencyKey(raw = fixedKey)
    private val features = "daily.asks\ndaily.morning\ndaily.scores-short-labels\nsleep.night-rating\ndashboard.hero-rings"
    private val told = mutableListOf<Pair<String, Map<String, String>>>()

    private suspend fun said(name: String, body: suspend () -> Any?) {
        val value = try {
            body().let { if (it == Unit) "done" else it }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            "failed"
        }
        told += name to tell(value)
    }

    /** The requests and the answers are both reported: one of them wrong hides the other otherwise. */
    private fun overview(name: String, run: suspend (World) -> Unit) {
        val requests = runCatching { flow(name, folder = "overview") { w, _ -> run(w) } }.exceptionOrNull()?.message.orEmpty()
        val recording = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/overview/$name.json")).readText()).jsonObject
        val ios = recording.getValue("told").jsonArray.map { it.jsonObject }.map { row ->
            row.getValue("name").jsonPrimitive.content to row.getValue("told").jsonObject.mapValues { it.value.jsonPrimitive.content }
        }
        val answers = ios.flatMapIndexed { index, (step, wanted) ->
            val (here, values) = told.getOrNull(index) ?: ("nothing" to emptyMap())
            if (here != step) listOf("$step: here $here") else differences(wanted, values).map { "$step.$it" }
        }
        assertEquals("", (listOf(requests).filter { it.isNotEmpty() } + answers).joinToString("\n"))
    }

    @Test
    fun `the start page`() = overview("home.digest") { w ->
        val repo = DailyDigestRepository(w.api, featureKeys = { features })
        said("digest") { repo.fetch() }
        said("morning") { repo.fetchMorning() }
        said("dismiss") { repo.dismiss("illness:episode-1") }
        said("keep") { repo.coachCheckinKeep("plan-1") }
        said("letGo") { repo.coachCheckinLetGo("plan-1") }
    }

    @Test
    fun `the tiles and their layout`() = overview("home.dashboard") { w ->
        val repo = DashboardRepository(w.api, heroItemKindsDeclared = { true }, featureKeys = { features })
        said("summary") { repo.summary() }
        said("snapshot") { repo.snapshotBriefing() }
        said("layout") { repo.widgetLayout() }
        val layout = repo.widgetLayout()
        said("saved") { repo.setWidgetLayout(layout) }
        said("reset") { repo.resetWidgetLayout() }
        said("token") { repo.currentWidgetLayoutToken() }
    }

    @Test
    fun `the health score`() = overview("home.healthScore") { w ->
        val repo = AnalyticsRepository(w.api)
        said("score") { repo.healthScore() }
        said("pillars") { repo.healthScorePillars() }
        said("history") { repo.healthScoreHistory(days = 30) }
        val config = HealthScoreConfigRepository(w.api)
        said("config") { config.fetch() }
        said("chosen") { config.update(listOf(HealthScorePillar.BloodPressure, HealthScorePillar.Sleep, HealthScorePillar.Activity)) }
    }

    @Test
    fun `closed hints`() = overview("home.hints") { w ->
        val repo = DismissedHintsRepository(w.api)
        said("list") { repo.list() }
        said("change") { repo.change(dismiss = listOf("home.widgets"), restore = listOf("labs.scan")) }
    }

    @Test
    fun `the overview of Insights`() = overview("insights.overview") { w ->
        val repo = InsightsRepository(w.api)
        said("cards") { repo.cards() }
        said("comprehensive") { repo.comprehensive() }
        said("correlations") { repo.correlations() }
        said("feedback") { repo.submitFeedback("rec-1", helpful = true, freeText = "Thanks") }
        said("read") { repo.readBriefing() }
        said("generated") { repo.generateBriefing(force = true) }
    }

    @Test
    fun `the layout of Insights`() = overview("insights.layout") { w ->
        val repo = InsightsLayoutRepository(w.api, w.outbox)
        said("layout") { repo.fetch() }
        val layout = repo.fetch()
        said("saved") { repo.update(layout.togglingVisibility("WEIGHT"), idempotencyKey = key) }
        said("reset") { repo.reset() }
    }

    @Test
    fun `the derived scores`() = overview("insights.derived") { w ->
        val repo = DerivedMetricsRepository(w.api)
        said("single") { repo.fetch(metric = "READINESS") }
        said("batch") { repo.fetchBatch(listOf("READINESS", "SLEEP_SCORE")) }
        said("sameTime") { repo.fetchSameTimeBaseline() }
        said("detail") { repo.fetchDetail(metric = "SLEEP_SCORE", day = "2026-12-20") }
        said("history") { repo.scoreHistory(score = "SLEEP_SCORE", days = 30) }
    }

    @Test
    fun `signals and patterns`() = overview("insights.signals") { w ->
        val repo = ClinicalSignalsRepository(w.api)
        said("health") { repo.fetchHealthStatus() }
        said("breathing") { repo.fetchBreathingScreening() }
        said("labs") { repo.fetchLabsChanges() }
        said("correlations") { CorrelationsDiscoveryRepository(w.api).fetch() }
        val patterns = PatternsRepository(w.api)
        said("patterns") { patterns.fetch() }
        said("dismissed") { patterns.setDismissed(true, patternId = "pattern-1") }
    }

    @Test
    fun `the pages of the heart and the recovery`() = overview("insights.reads") { w ->
        val ecg = EcgRepository(w.api)
        said("ecg") { ecg.fetchList() }
        said("ecgDetail") { ecg.fetchDetail("ecg-1") }
        said("rhythm") { RhythmEventsRepository(w.api).fetch() }
        said("recovery") { RecoveryInsightsRepository(w.api).fetch() }
        said("narrative") { NarrativeRepository(w.api).fetch(NarrativeDTO.Period.week, locale = "de") }
        said("pulseDay") { IntradayPulseRepository(w.api).fetch(dateKey = "2026-12-20", todayKey = "2026-12-23") }
        said("vitalDay") { IntradayVitalRepository(w.api).fetch(IntradayVitalDTO.Kind.spo2, dateKey = null, todayKey = "2026-12-23") }
    }

    @Test
    fun `the nights`() = overview("insights.sleep") { w ->
        val repo = SleepNightRepository(w.api)
        said("night") { repo.night(forDayKey = "2026-12-22") }
        said("rate") { repo.rate(dayKey = "2026-12-22", rating = SleepRatingLevel.good) }
        val insights = SleepInsightsRepository(w.api)
        said("rhythm") { insights.rhythm() }
        said("stages") { insights.stageBreakdown() }
    }

    @Test
    fun `the timeline`() = overview("timeline") { w ->
        val repo = TimelineRepository(w.api)
        said("timeline") {
            repo.fetchTimeline(TimelineZoom.quarter, from = "2026-10-01", to = "2026-12-23", values = listOf("WEIGHT", "RESTING_HEART_RATE"))
        }
        said("labs") { repo.fetchLabs(from = "2026-10-01", to = "2026-12-23", markerKey = "marker:ldl") }
    }

    @Test
    fun `what the coach knows from the person`() = overview("coach.aboutMe") { w ->
        val repo = CoachAboutMeRepository(w.api, w.outbox)
        val before = CoachAboutMeWrite(aboutMe = "Runner", conditions = "", allergies = "", coachFocus = "")
        val after = before.copy(allergies = "Pollen", coachFocus = "Sleep")
        said("read") { repo.get() }
        said("saved") { repo.save(CoachAboutMeFieldChanges(from = before, to = after)) }
        said("updated") { repo.update(after) }
        said("adopted") { repo.adopt(CoachAboutMeAdoptWrite(question = "Do you smoke?", answer = "No"), idempotencyKey = key) }
        said("remembered") { repo.adopt(CoachAboutMeAdoptWrite(question = null, answer = "I work at night"), idempotencyKey = key) }
        said("dismissed") { repo.dismissQuestion(CoachAboutMeDismissWrite(question = "Do you smoke?"), idempotencyKey = key) }
    }

    @Test
    fun `earlier conversations and what the coach remembers`() = overview("coach.history") { w ->
        val repo = CoachConversationHistoryRepository(w.api)
        said("list") { repo.list() }
        said("more") { repo.list(cursor = "cursor-1", limit = 20) }
        said("detail") { repo.detail("conversation-1") }
        said("delete") { repo.deleteConversation("conversation-1") }
        val facts = CoachFactsRepository(w.api)
        said("facts") { facts.list() }
        said("forget") { facts.forget("fact-1") }
        said("forgetAll") { facts.forgetAll() }
        said("accept") { CoachCadenceSuggestionsRepository(w.api).act("weight-weekly", CoachCadenceSuggestionsRepository.Action.accept) }
        val service = CoachServerService(w.api)
        said("nudge") { service.nudgeStatus() }
        said("seen") { service.markCoachSeen() }
    }

    @Test
    fun `a conversation`() = overview("coach.turn") { w ->
        val service = CoachServerService(w.api)
        val plan = CoachServerService.TurnDecision.Plan(CoachServerService.PlanAnswer(messageId = "message-1", planId = "plan-1", accept = true))
        val memory = CoachServerService.TurnDecision.Memory(
            CoachServerService.MemoryAnswer(messageId = "message-1", proposalId = "proposal-1", accept = false),
        )
        said("first") {
            service.respond(
                message = "How did I sleep?", conversationId = null, locale = "de",
                scope = CoachScopeWire(sources = listOf("sleep", "hrv"), window = "last30days"), prefill = "How did I sleep?",
            )
        }
        said("second") { service.respond(message = "Yes", conversationId = "conversation-1", locale = "de", decision = plan) }
        said("third") { service.respond(message = "No", conversationId = "conversation-1", locale = "en", decision = memory) }
        // The recording is older than the mark for the server's own words, so there is none in it.
        val unmarked = mapOf("fixedText" to "nil", "fixedIsUnsaved" to "false").entries
        told.replaceAll { (step, values) -> step to values.filter { it !in unmarked } }
    }

    @Test
    fun `the consent on the server`() = overview("coach.consent") { w ->
        val repo = ConsentReceiptRepository(w.api)
        said("active") { repo.hasActiveFullConsentReceipt() }
        said("minted") { repo.mintFullConsentReceipt(artefact = "{}", signedAt = moment) }
        said("recorded") { repo.recordAcceptedConsent(artefact = "{}", checkExisting = true) }
        said("revoked") { repo.revokeAll() }
    }

    @Test
    fun `links, reports and what may be in them`() = overview("sharing") { w ->
        val repo = ShareLinkRepository(w.api)
        said("links") { repo.list() }
        said("created") {
            repo.create(
                CreateShareLinkBody(
                    label = "Practice", rangeStart = "2026-09-24", rangeEnd = null, expiresAt = "2027-01-22T00:00:00.000Z",
                    selection = ReportSelection(leaves = listOf("WEIGHT", "MEDICATIONS")),
                ),
                elevation = "proof-1",
            )
        }
        said("revoked") { repo.revoke("link-1") }
        val profiles = ReportSelectionRepository(w.api)
        said("profile") { profiles.fetch() }
        said("replaced") {
            profiles.replace(
                SavedReportProfile(
                    selection = ReportSelection(leaves = listOf("WEIGHT", "MEDICATIONS")), format = ReportFormat.fhir, rangeDays = 180, includeCharts = false,
                ),
            )
        }
        said("capabilities") { ServerCapabilitiesRepository(w.api).fetch() }
        said("report") {
            DoctorReportService(w.api)
                .downloadPDF(days = 90, locale = "de", selection = ReportSelection(leaves = listOf("WEIGHT")), practiceName = "Practice").size
        }
    }

    @Test
    fun `records and badges`() = overview("records") { w ->
        val repo = PersonalRecordsRepository(w.api)
        said("all") { repo.list() }
        said("weight") { repo.list(metricType = "WEIGHT", limit = 20) }
        said("achievements") { AchievementsRepository(w.api).list() }
    }
}
