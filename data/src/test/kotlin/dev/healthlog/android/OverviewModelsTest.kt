package dev.healthlog.android

import dev.healthlog.android.models.AIAccountBlock
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.AIProviderState
import dev.healthlog.android.models.AIStandingConsent
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.models.AIUsageOption
import dev.healthlog.android.models.AIUsageState
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.models.AlertLevel
import dev.healthlog.android.models.AnalyticsHealthScoreEnvelope
import dev.healthlog.android.models.AnalyticsSleepStagesEnvelope
import dev.healthlog.android.models.AuthMeCoachReasoning
import dev.healthlog.android.models.AuthMeDismissedHints
import dev.healthlog.android.models.AverageSleepDTO
import dev.healthlog.android.models.BPCompliancePoint
import dev.healthlog.android.models.BPMedicationCorrelation
import dev.healthlog.android.models.BPTargets
import dev.healthlog.android.models.ChronotypeDTO
import dev.healthlog.android.models.Citation
import dev.healthlog.android.models.CoachAboutMeAdoptResult
import dev.healthlog.android.models.CoachAboutMeDTO
import dev.healthlog.android.models.CoachAboutMeQuestionsResult
import dev.healthlog.android.models.CoachConversationDetailDTO
import dev.healthlog.android.models.CoachConversationMessageDTO
import dev.healthlog.android.models.CoachConversationSummaryDTO
import dev.healthlog.android.models.CoachConversationsPageDTO
import dev.healthlog.android.models.CoachFactDTO
import dev.healthlog.android.models.CoachFactDeleteResponse
import dev.healthlog.android.models.CoachFactsClearResponse
import dev.healthlog.android.models.CoachFactsListResponse
import dev.healthlog.android.models.CoachReasoningState
import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.CorrelationDiscoveryResponse
import dev.healthlog.android.models.CorrelationFinding
import dev.healthlog.android.models.CorrelationPattern
import dev.healthlog.android.models.CorrelationPatternDismissal
import dev.healthlog.android.models.CorrelationPatternsResponse
import dev.healthlog.android.models.CorrelationStat
import dev.healthlog.android.models.CorrelationStrength
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyBriefing
import dev.healthlog.android.models.DailyBriefingRead
import dev.healthlog.android.models.DailyBriefingSignal
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.DashboardBriefingState
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardScoreRing
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardTileComparison
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.DerivedBatchResponse
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.DisableCoachDTO
import dev.healthlog.android.models.DiscoveredCorrelation
import dev.healthlog.android.models.DismissedHintsAnswer
import dev.healthlog.android.models.DocumentsAutoAiReadDTO
import dev.healthlog.android.models.EcgDetailDTO
import dev.healthlog.android.models.EcgListDTO
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.models.Greeting
import dev.healthlog.android.models.HealthAlert
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScoreActivityParts
import dev.healthlog.android.models.HealthScoreBasis
import dev.healthlog.android.models.HealthScoreCompositionNotice
import dev.healthlog.android.models.HealthScoreConfidence
import dev.healthlog.android.models.HealthScoreConfidenceBand
import dev.healthlog.android.models.HealthScoreConfig
import dev.healthlog.android.models.HealthScoreDeltaReason
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.models.HealthScoreTension
import dev.healthlog.android.models.Insight
import dev.healthlog.android.models.InsightRecommendation
import dev.healthlog.android.models.InsightSeverity
import dev.healthlog.android.models.InsightWarning
import dev.healthlog.android.models.InsightsBreathingScreeningDTO
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsLayoutSection
import dev.healthlog.android.models.InsightsLayoutTile
import dev.healthlog.android.models.InsightsPrivacySettingsDTO
import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.KeyFinding
import dev.healthlog.android.models.KeyFindingTone
import dev.healthlog.android.models.MeasurementAvailabilityDTO
import dev.healthlog.android.models.MedicationComplianceSummary
import dev.healthlog.android.models.MetricSource
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.MoodBPPoint
import dev.healthlog.android.models.MoodPulsePoint
import dev.healthlog.android.models.MoodWeightPoint
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.Rationale
import dev.healthlog.android.models.Recommendation
import dev.healthlog.android.models.RecommendationSeverity
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.RestModeAnnotation
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.models.SavedReportProfile
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.models.ScoreDetailEnvelope
import dev.healthlog.android.models.ScoreHistoryEnvelope
import dev.healthlog.android.models.ScoreMethod
import dev.healthlog.android.models.ServerCapabilities
import dev.healthlog.android.models.ShareLinkDTO
import dev.healthlog.android.models.ShareLinkListResponse
import dev.healthlog.android.models.SleepDebtDTO
import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepNightEnvelope
import dev.healthlog.android.models.SleepNightOverlayMetric
import dev.healthlog.android.models.SleepNightOverlays
import dev.healthlog.android.models.SleepNightTimeline
import dev.healthlog.android.models.SleepRhythmDTO
import dev.healthlog.android.models.SleepSegment
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepSourceDiscrepancy
import dev.healthlog.android.models.SleepStageBreakdownDTO
import dev.healthlog.android.models.SleepStageNight
import dev.healthlog.android.models.SnapshotScorePillar
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.models.TimelineLabMarker
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineLabRead
import dev.healthlog.android.models.TimelineLabReport
import dev.healthlog.android.models.TimelineLabSeries
import dev.healthlog.android.models.TimelineLane
import dev.healthlog.android.models.TimelineRange
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineSymptomOption
import dev.healthlog.android.models.TimelineSymptomSeries
import dev.healthlog.android.models.TimelineValuePoint
import dev.healthlog.android.models.TimelineValueSeries
import dev.healthlog.android.models.TrendDirection
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSlope
import dev.healthlog.android.models.WarningSeverity
import dev.healthlog.android.models.WeightBPPoint
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.services.ai.CrisisGate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The JSON of the iOS tests and what the models of iOS make of it, computed by
 * `tools/overview`: every field of the value, or that the text is refused, and
 * what is written again.
 */
class OverviewModelsTest {
    private val language = Locale.getDefault()

    @Before
    fun prepare() {
        Locale.setDefault(Locale.US)
        HLClock.hold(Instant.parse("2026-12-24T08:00:00Z"), ZoneId.of("Europe/Berlin"))
    }

    @After
    fun finish() {
        HLClock.release()
        Locale.setDefault(language)
    }

    private fun cases(file: String): List<JsonObject> = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/overview/$file.json")).readText())
        .jsonObject.getValue("cases").jsonArray.map { it.jsonObject }.also { check(it.isNotEmpty()) }

    private fun told(row: JsonObject): Map<String, String> = row.getValue("told").jsonObject.mapValues { it.value.jsonPrimitive.content }

    @Test
    fun `every field of every model`() {
        val wrong = cases("models").flatMap { row ->
            val type = row.getValue("type").jsonPrimitive.content
            val json = row.getValue("json")
            val value = tryOrNull { hlJson.decodeFromJsonElement(models.getValue(type), json) }
            val lines = when {
                "told" !in row -> if (value == null) emptyList() else listOf("iOS refuses it")
                value == null -> listOf("refused here")
                else -> differences(told(row), tell(value))
            }
            lines.map { "$type.$it" to json }
        }
        assertEquals("", summary(wrong))
    }

    /** Only what iOS writes is compared: a type that is only read here says so by failing. */
    @Test
    fun `every model written again`() {
        val wrong = cases("models").filter { "written" in it }.flatMap { row ->
            val type = row.getValue("type").jsonPrimitive.content
            val value = tryOrNull { hlJson.decodeFromJsonElement(models.getValue(type), row.getValue("json")) }
            when {
                value == null || type in onlyRead -> emptyList()
                else -> {
                    val here = tryOrNull { hlJson.encodeToJsonElement(models.getValue(type), value) }
                    if (here != null && canonical(here) == canonical(row.getValue("written"))) emptyList()
                    else listOf("$type: iOS ${canonical(row.getValue("written"))}, here ${here?.let(::canonical)}" to row.getValue("json"))
                }
            }
        }
        assertEquals("", summary(wrong))
    }

    @Test
    fun `what the coach does not answer`() {
        val wrong = cases("crisis").flatMap { row ->
            val text = row.getValue("text")
            val match = CrisisGate.evaluate(text.jsonPrimitive.content)
            differences(told(row), if (match == null) emptyMap() else tell(match)).map { it to text }
        }
        assertEquals("", summary(wrong))
    }

    /** Each kind of difference once, with how often it comes and one text that has it. */
    private fun summary(wrong: List<Pair<String, JsonElement>>): String = wrong
        .groupBy { (line, _) -> line.replace(Regex("\\[\\d+]"), "[]").substringBefore(": ") }
        .map { (_, rows) -> "${rows.size} x ${rows.first().first.take(300)}   in ${rows.minOf { it.second.toString().take(300) }}" }
        .joinToString("\n")

    private fun canonical(element: JsonElement): String = when (element) {
        is JsonObject -> element.toSortedMap().entries.joinToString(",", "{", "}") { (name, value) -> "$name:${canonical(value)}" }
        is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) "\"${element.content}\"" else element.content.toDoubleOrNull()?.toString() ?: element.content
    }

    /** iOS can write these and never does. Here they have no way of being written, so nobody stores one by mistake. */
    private val onlyRead = setOf(
        "Achievement", "DailyAsk", "DailyDigest", "DailyPriorityItem", "DashboardSnapshotBriefing", "SleepNightDTO", "SleepNightOverlays", "SleepSession",
        "DocumentsAutoAiReadDTO", "DisableCoachDTO", "InsightsPrivacySettingsDTO",
    )

    @Suppress("UNCHECKED_CAST")
    private val models: Map<String, KSerializer<Any>> = mapOf(
        "AIUnavailableReason" to serializer<AIUnavailableReason>(),
        "AICapabilityState" to serializer<AICapabilityState>(),
        "AIProviderState" to serializer<AIProviderState>(),
        "AIAccountBlock" to serializer<AIAccountBlock>(),
        "AIInsightResponse" to serializer<AIInsightResponse>(),
        "Recommendation" to serializer<Recommendation>(),
        "RecommendationSeverity" to serializer<RecommendationSeverity>(),
        "Rationale" to serializer<Rationale>(),
        "MetricSource" to serializer<MetricSource>(),
        "Citation" to serializer<Citation>(),
        "InsightWarning" to serializer<InsightWarning>(),
        "WarningSeverity" to serializer<WarningSeverity>(),
        "DailyBriefing" to serializer<DailyBriefing>(),
        "DailyBriefingSignal" to serializer<DailyBriefingSignal>(),
        "KeyFinding" to serializer<KeyFinding>(),
        "KeyFindingTone" to serializer<KeyFindingTone>(),
        "AIStandingConsent" to serializer<AIStandingConsent>(),
        "AIUsageOption" to serializer<AIUsageOption>(),
        "AIUsageState" to serializer<AIUsageState>(),
        "Achievement" to serializer<Achievement>(),
        "InsightsHealthStatusDTO" to serializer<InsightsHealthStatusDTO>(),
        "InsightsBreathingScreeningDTO" to serializer<InsightsBreathingScreeningDTO>(),
        "InsightsLabsChangesDTO" to serializer<InsightsLabsChangesDTO>(),
        "CoachAboutMeDTO" to serializer<CoachAboutMeDTO>(),
        "CoachAboutMeAdoptResult" to serializer<CoachAboutMeAdoptResult>(),
        "CoachAboutMeQuestionsResult" to serializer<CoachAboutMeQuestionsResult>(),
        "CoachConversationSummaryDTO" to serializer<CoachConversationSummaryDTO>(),
        "CoachConversationsPageDTO" to serializer<CoachConversationsPageDTO>(),
        "CoachConversationMessageDTO" to serializer<CoachConversationMessageDTO>(),
        "CoachConversationDetailDTO" to serializer<CoachConversationDetailDTO>(),
        "CoachFactDTO" to serializer<CoachFactDTO>(),
        "CoachFactsListResponse" to serializer<CoachFactsListResponse>(),
        "CoachFactDeleteResponse" to serializer<CoachFactDeleteResponse>(),
        "CoachFactsClearResponse" to serializer<CoachFactsClearResponse>(),
        "CoachReasoningState" to serializer<CoachReasoningState>(),
        "AuthMeCoachReasoning" to serializer<AuthMeCoachReasoning>(),
        "ComprehensiveDigest" to serializer<ComprehensiveDigest>(),
        "MetricSummary" to serializer<MetricSummary>(),
        "TrendSlope" to serializer<TrendSlope>(),
        "TrendDirection" to serializer<TrendDirection>(),
        "BPTargets" to serializer<BPTargets>(),
        "CorrelationStat" to serializer<CorrelationStat>(),
        "CorrelationStrength" to serializer<CorrelationStrength>(),
        "WeightBPPoint" to serializer<WeightBPPoint>(),
        "BPMedicationCorrelation" to serializer<BPMedicationCorrelation>(),
        "BPCompliancePoint" to serializer<BPCompliancePoint>(),
        "MoodBPPoint" to serializer<MoodBPPoint>(),
        "MoodWeightPoint" to serializer<MoodWeightPoint>(),
        "MoodPulsePoint" to serializer<MoodPulsePoint>(),
        "MedicationComplianceSummary" to serializer<MedicationComplianceSummary>(),
        "HealthAlert" to serializer<HealthAlert>(),
        "AlertLevel" to serializer<AlertLevel>(),
        "CorrelationDiscoveryResponse" to serializer<CorrelationDiscoveryResponse>(),
        "DiscoveredCorrelation" to serializer<DiscoveredCorrelation>(),
        "CorrelationPattern" to serializer<CorrelationPattern>(),
        "CorrelationPatternsResponse" to serializer<CorrelationPatternsResponse>(),
        "CorrelationPatternDismissal" to serializer<CorrelationPatternDismissal>(),
        "DailyAsk" to serializer<DailyAsk>(),
        "DailyBriefingRead" to serializer<DailyBriefingRead>(),
        "DailyDigest" to serializer<DailyDigest>(),
        "DailyPriorityItem" to serializer<DailyPriorityItem>(),
        "DailyMorning" to serializer<DailyMorning>(),
        "DashboardSummary" to serializer<DashboardSummary>(),
        "Greeting" to serializer<Greeting>(),
        "ComplianceSnapshot" to serializer<ComplianceSnapshot>(),
        "DashboardMetric" to serializer<DashboardMetric>(),
        "TrendIndicator" to serializer<TrendIndicator>(),
        "DashboardScoreRing" to serializer<DashboardScoreRing>(),
        "DashboardBriefingState" to serializer<DashboardBriefingState>(),
        "DashboardSnapshotBriefing" to serializer<DashboardSnapshotBriefing>(),
        "DashboardTileComparison" to serializer<DashboardTileComparison>(),
        "DashboardWidgetLayout" to serializer<DashboardWidgetLayout>(),
        "DashboardWidgetConfig" to serializer<DashboardWidgetConfig>(),
        "DerivedBatchResponse" to serializer<DerivedBatchResponse>(),
        "DerivedMetricDTO" to serializer<DerivedMetricDTO>(),
        "AuthMeDismissedHints" to serializer<AuthMeDismissedHints>(),
        "DismissedHintsAnswer" to serializer<DismissedHintsAnswer>(),
        "EcgListDTO" to serializer<EcgListDTO>(),
        "EcgRecordingDTO" to serializer<EcgRecordingDTO>(),
        "EcgDetailDTO" to serializer<EcgDetailDTO>(),
        "HealthScore" to serializer<HealthScore>(),
        "HealthScoreBasis" to serializer<HealthScoreBasis>(),
        "HealthScoreCompositionNotice" to serializer<HealthScoreCompositionNotice>(),
        "HealthScoreConfidence" to serializer<HealthScoreConfidence>(),
        "HealthScoreConfidenceBand" to serializer<HealthScoreConfidenceBand>(),
        "SnapshotScorePillar" to serializer<SnapshotScorePillar>(),
        "HealthScorePillar" to serializer<HealthScorePillar>(),
        "HealthScoreDeltaReason" to serializer<HealthScoreDeltaReason>(),
        "RestModeAnnotation" to serializer<RestModeAnnotation>(),
        "HealthScoreTension" to serializer<HealthScoreTension>(),
        "HealthScoreActivityParts" to serializer<HealthScoreActivityParts>(),
        "HealthScoreConfig" to serializer<HealthScoreConfig>(),
        "HealthScorePillarReport" to serializer<HealthScorePillarReport>(),
        "AnalyticsHealthScoreEnvelope" to serializer<AnalyticsHealthScoreEnvelope>(),
        "ScoreHistoryEnvelope" to serializer<ScoreHistoryEnvelope>(),
        "Insight" to serializer<Insight>(),
        "InsightSeverity" to serializer<InsightSeverity>(),
        "InsightRecommendation" to serializer<InsightRecommendation>(),
        "CorrelationFinding" to serializer<CorrelationFinding>(),
        "InsightsLayout" to serializer<InsightsLayout>(),
        "InsightsLayoutSection" to serializer<InsightsLayoutSection>(),
        "InsightsLayoutTile" to serializer<InsightsLayoutTile>(),
        "IntradayPulseDTO" to serializer<IntradayPulseDTO>(),
        "IntradayVitalDTO" to serializer<IntradayVitalDTO>(),
        "MeasurementAvailabilityDTO" to serializer<MeasurementAvailabilityDTO>(),
        "NarrativeDTO" to serializer<NarrativeDTO>(),
        "PersonalRecordDTO" to serializer<PersonalRecordDTO>(),
        "RecoveryInsightsDTO" to serializer<RecoveryInsightsDTO>(),
        "ReportSelection" to serializer<ReportSelection>(),
        "SavedReportProfile" to serializer<SavedReportProfile>(),
        "RhythmEventsDTO" to serializer<RhythmEventsDTO>(),
        "ScoreDetail" to serializer<ScoreDetail>(),
        "ScoreDetailEnvelope" to serializer<ScoreDetailEnvelope>(),
        "ScoreMethod" to serializer<ScoreMethod>(),
        "ServerCapabilities" to serializer<ServerCapabilities>(),
        "ShareLinkDTO" to serializer<ShareLinkDTO>(),
        "ShareLinkListResponse" to serializer<ShareLinkListResponse>(),
        "SleepNightDTO" to serializer<SleepNightDTO>(),
        "SleepNightEnvelope" to serializer<SleepNightEnvelope>(),
        "SleepSession" to serializer<SleepSession>(),
        "SleepSourceDiscrepancy" to serializer<SleepSourceDiscrepancy>(),
        "SleepSegment" to serializer<SleepSegment>(),
        "SleepNightOverlays" to serializer<SleepNightOverlays>(),
        "SleepNightOverlayMetric" to serializer<SleepNightOverlayMetric>(),
        "SleepNightTimeline" to serializer<SleepNightTimeline>(),
        "SleepRhythmDTO" to serializer<SleepRhythmDTO>(),
        "SleepDebtDTO" to serializer<SleepDebtDTO>(),
        "AverageSleepDTO" to serializer<AverageSleepDTO>(),
        "ChronotypeDTO" to serializer<ChronotypeDTO>(),
        "SleepStageBreakdownDTO" to serializer<SleepStageBreakdownDTO>(),
        "SleepStageNight" to serializer<SleepStageNight>(),
        "AnalyticsSleepStagesEnvelope" to serializer<AnalyticsSleepStagesEnvelope>(),
        "TimelineLabRead" to serializer<TimelineLabRead>(),
        "TimelineLabMarker" to serializer<TimelineLabMarker>(),
        "TimelineLabSeries" to serializer<TimelineLabSeries>(),
        "TimelineLabBand" to serializer<TimelineLabBand>(),
        "TimelineLabPoint" to serializer<TimelineLabPoint>(),
        "TimelineLabReport" to serializer<TimelineLabReport>(),
        "TimelineRead" to serializer<TimelineRead>(),
        "TimelineRange" to serializer<TimelineRange>(),
        "TimelineLane" to serializer<TimelineLane>(),
        "TimelineItem" to serializer<TimelineItem>(),
        "TimelineValueSeries" to serializer<TimelineValueSeries>(),
        "TimelineValuePoint" to serializer<TimelineValuePoint>(),
        "TimelineSymptomSeries" to serializer<TimelineSymptomSeries>(),
        "TimelineSymptomOption" to serializer<TimelineSymptomOption>(),
        "LabRangeStatus" to serializer<LabRangeStatus>(),
        "DocumentsAutoAiReadDTO" to serializer<DocumentsAutoAiReadDTO>(),
        "DisableCoachDTO" to serializer<DisableCoachDTO>(),
        "InsightsPrivacySettingsDTO" to serializer<InsightsPrivacySettingsDTO>(),
    ) as Map<String, KSerializer<Any>>
}
