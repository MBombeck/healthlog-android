package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The answer of `GET /api/insights/comprehensive`. The digest stands in the body itself. */
@Serializable(with = AIInsightResponse.Serializer::class)
data class AIInsightResponse(val digest: ComprehensiveDigest?) {
    internal object Serializer : HandWrittenCodable<AIInsightResponse>("AIInsightResponse") {
        override fun init(c: KeyedDecodingContainer) =
            AIInsightResponse(tryOrNull { c.json.decodeFromJsonElement(ComprehensiveDigest.serializer(), c.values) })

        override fun encode(value: AIInsightResponse, c: KeyedEncodingContainer) = c.encodeIfPresent(value.digest?.summaries, "summaries")
    }
}

// omitted: insights, trends, correlations and the rest of the body: the Insights overview, with its own package
// omitted: Citation, DailyBriefing, DailyBriefingSignal, InsightWarning, KeyFinding, KeyFindingTone, MetricSource: the briefing and the recommendations of the Insights overview, with its package
// omitted: Rationale, Recommendation, RecommendationSeverity, WarningSeverity, citations, comparedTo: the briefing and the recommendations of the Insights overview, with its package
// omitted: dailyBriefing, dataWindow, delta, detail, deviation, good, headline, id, important, info, keyFindings: the briefing and the recommendations of the Insights overview, with its package
// omitted: message, metricSource, n, normalizedWireValue, nudge, paragraph, promptVersion, provider: the briefing and the recommendations of the Insights overview, with its package
// omitted: providerLabel, rationale, recommendations, severity, signalsOfDay, sortRank, sourceMetric: the briefing and the recommendations of the Insights overview, with its package
// omitted: sourceWindow, suggestion, summary, text, timeRange, tone, topic, type, unknown, unknownFallback: the briefing and the recommendations of the Insights overview, with its package
// omitted: urgent, warning, warnings, watch, wireVocabulary: the briefing and the recommendations of the Insights overview, with its package
