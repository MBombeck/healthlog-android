package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/insights/comprehensive`, of which a metric page reads the summaries. */
@Serializable(with = ComprehensiveDigest.Serializer::class)
data class ComprehensiveDigest(val summaries: Map<String, MetricSummary>? = null) {
    internal object Serializer : HandWrittenCodable<ComprehensiveDigest>("ComprehensiveDigest") {
        override fun init(c: KeyedDecodingContainer) = ComprehensiveDigest(
            // One it cannot read drops alone.
            summaries = tryOrNull { c.decodeIfPresent<Map<String, DigestLossyBox>>("summaries") }
                ?.mapNotNull { (key, box) -> box.value?.let { key to it } }?.toMap(),
        )

        override fun encode(value: ComprehensiveDigest, c: KeyedEncodingContainer) = c.encodeIfPresent(value.summaries, "summaries")
    }

    @Serializable(with = DigestLossyBoxSerializer::class)
    internal class DigestLossyBox(val value: MetricSummary?)

    internal object DigestLossyBoxSerializer : HandWrittenCodable<DigestLossyBox>("ComprehensiveDigest.DigestLossyBox") {
        override fun init(c: KeyedDecodingContainer) =
            DigestLossyBox(tryOrNull { c.json.decodeFromJsonElement(MetricSummary.serializer(), c.values) })
    }
}

@Serializable
data class MetricSummary(
    val count: Int? = null,
    val latest: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val mean: Double? = null,
    val avg7: Double? = null,
    val avg30: Double? = null,
    val slope7: TrendSlope? = null,
    val slope30: TrendSlope? = null,
    val slope90: TrendSlope? = null,
    val anomalyCount: Int? = null,
    val avg30LastMonth: Double? = null,
    val avg30LastYear: Double? = null,
)

@Serializable
data class TrendSlope(val slope: Double? = null, val direction: TrendDirection? = null, val confidence: Double? = null)

@Serializable(with = TrendDirection.Serializer::class)
enum class TrendDirection(override val rawValue: String) : RawRepresentable {
    up("up"),
    down("down"),
    stable("stable"),

    /** Shown as no direction, never as a guess. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<TrendDirection>(entries, unknownFallback = unknown, wireVocabulary = "digest trend direction") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}

// omitted: BMIClassification, BPClassification, BPTargets, CorrelationStat, CorrelationStrength, BPMedicationCorrelation: the Insights overview
// omitted: WeightBPPoint, BPCompliancePoint, MoodBPPoint, MoodWeightPoint, MoodPulsePoint: the Insights overview
// omitted: MedicationComplianceSummary, HealthAlert, AlertLevel, nonEmpty: the Insights overview
// omitted: alerts, bmi, bmiClassification, bpClassification, bpMedicationCorrelation, bpMedicationScatterData: fields of the types named above
// omitted: bpPctInTarget, bpTargets, category, compliance30, compliance7, continuityPct, danger, dataSpanDays: fields of the types named above
// omitted: diaHigh, diaLow, dose, hasProvider, highNormal, hypertensionGrade1, hypertensionGrade2: fields of the types named above
// omitted: hypertensionGrade3, id, info, keine, level, medicationCount, medications, message, missed7, moderat: fields of the types named above
// omitted: mood, moodBpCorrelation, moodBpScatterData, moodPulseCorrelation, moodPulseScatterData, moodSummary: fields of the types named above
// omitted: moodWeightCorrelation, moodWeightScatterData, n, name, normal, obeseGradeI, obeseGradeII: fields of the types named above
// omitted: obeseGradeIII, optimal, overweight, pulse, r, scatterData, schwach, skipped7, stark, streak, strength: fields of the types named above
// omitted: success, sysBP, sysHigh, sysLow, taken7, title, totalMeasurements, underweight, warning, weight: fields of the types named above
// omitted: weightBpCorrelation: fields of the types named above
