package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** One card of `GET /api/insights/cards`. */
@Serializable
data class Insight(
    val id: String,
    val title: String,
    val summary: String,
    val body: String? = null,
    val severity: InsightSeverity,
    val recommendations: List<InsightRecommendation>,
    val generatedAt: WireDate,
    val provider: String,
)

@Serializable(with = InsightSeverity.Serializer::class)
enum class InsightSeverity(override val rawValue: String) : RawRepresentable {
    info("info"), good("good"), caution("caution"), alert("alert"), unknown("unknown");

    object Serializer : TolerantServerEnum<InsightSeverity>(entries, unknownFallback = unknown, wireVocabulary = "insight severity") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}

@Serializable
data class InsightRecommendation(val id: String, val label: String, val actionURL: String? = null)

@Serializable
data class CorrelationFinding(
    val id: String,
    val leftMetric: String,
    val rightMetric: String,
    val coefficient: Double,
    val sampleSize: Int,
)

// inlined: providerFamilyLabel: in AIInsightResponse, which calls it
