package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** `GET /api/insights/comprehensive`, of which a metric page reads the summaries and what the server says about the blood pressure. */
@Serializable(with = ComprehensiveDigest.Serializer::class)
data class ComprehensiveDigest(
    val summaries: Map<String, MetricSummary>? = null,
    val bpClassification: BPClassification? = null,
    /** Of the last 90 days. */
    val bpPctInTarget: Int? = null,
    val bpTargets: BPTargets? = null,
    val weightBpCorrelation: CorrelationStat? = null,
    /** The days behind [weightBpCorrelation]. */
    val scatterData: List<WeightBPPoint>? = null,
) {
    /** Every field on its own: one that cannot be read is "not sent". */
    internal object Serializer : HandWrittenCodable<ComprehensiveDigest>("ComprehensiveDigest") {
        override fun init(c: KeyedDecodingContainer) = ComprehensiveDigest(
            // One it cannot read drops alone.
            summaries = tryOrNull { c.decodeIfPresent<Map<String, DigestLossyBox>>("summaries") }
                ?.mapNotNull { (key, box) -> box.value?.let { key to it } }?.toMap(),
            bpClassification = BPClassification.decode(c, forKey = "bpClassification"),
            bpPctInTarget = tryOrNull { c.decodeIfPresent<Double>("bpPctInTarget") }?.takeIf { it.isFinite() }?.rounded()?.toInt(),
            bpTargets = tryOrNull { c.decodeIfPresent<BPTargets>("bpTargets") },
            weightBpCorrelation = tryOrNull { c.decodeIfPresent<CorrelationStat>("weightBpCorrelation") },
            scatterData = if (!c.contains("scatterData") || c.decodeNil("scatterData")) {
                null
            } else {
                tryOrNull { c.decodeLossyArray<WeightBPPoint>("scatterData") }
            },
        )

        override fun encode(value: ComprehensiveDigest, c: KeyedEncodingContainer) = value.encodeFields(c)
    }

    /** Also the body of [AIInsightResponse], which is stored. */
    internal fun encodeFields(c: KeyedEncodingContainer) {
        c.encodeIfPresent(summaries, "summaries")
        c.encodeIfPresent(bpClassification?.rawValue, "bpClassification")
        c.encodeIfPresent(bpPctInTarget, "bpPctInTarget")
        c.encodeIfPresent(bpTargets, "bpTargets")
        c.encodeIfPresent(weightBpCorrelation, "weightBpCorrelation")
        c.encodeIfPresent(scatterData, "scatterData")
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

// MARK: - Blood pressure

/** The category of the 30-day average after ESH. */
enum class BPClassification(override val rawValue: String) : RawRepresentable {
    optimal("optimal"),
    normal("normal"),
    highNormal("high_normal"),
    hypertensionGrade1("hypertension_grade_1"),
    hypertensionGrade2("hypertension_grade_2"),
    hypertensionGrade3("hypertension_grade_3"),

    /** Never read as normal: that would be the dangerous guess. */
    unknown("unknown"),
    ;

    companion object {
        /** A string, or an object with a `category`. */
        internal fun decode(c: KeyedDecodingContainer, forKey: String): BPClassification? {
            val raw = c.values[forKey]
            val word = (raw as? JsonObject)?.get("category") ?: raw
            return (word as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::normalise)
        }

        private fun normalise(raw: String): BPClassification = when (raw.lowercase().replace(" ", "_").replace("-", "_")) {
            "optimal" -> optimal
            "normal" -> normal
            "high_normal", "elevated" -> highNormal
            "hypertension_grade_1", "hypertension_grade_i" -> hypertensionGrade1
            "hypertension_grade_2", "hypertension_grade_ii" -> hypertensionGrade2
            "hypertension_grade_3", "hypertension_grade_iii" -> hypertensionGrade3
            else -> unknown
        }
    }
}

@Serializable
data class BPTargets(val sysLow: Double? = null, val sysHigh: Double? = null, val diaLow: Double? = null, val diaHigh: Double? = null)

// MARK: - Correlations

@Serializable
data class CorrelationStat(
    /** -1 to 1. */
    val r: Double,
    val strength: CorrelationStrength? = null,
    /** The days compared. */
    val n: Int,
)

@Serializable(with = CorrelationStrength.Serializer::class)
enum class CorrelationStrength(override val rawValue: String) : RawRepresentable {
    stark("stark"),
    moderat("moderat"),
    schwach("schwach"),

    /** Also a word this build does not know. */
    keine("keine"),
    ;

    object Serializer : TolerantServerEnum<CorrelationStrength>(entries, unknownFallback = keine, wireVocabulary = "correlation strength") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}

/** One day with a weight and a pressure. */
@Serializable
data class WeightBPPoint(val weight: Double, val sysBP: Double)

// omitted: BMIClassification, BPMedicationCorrelation: the Insights overview
// omitted: BPCompliancePoint, MoodBPPoint, MoodWeightPoint, MoodPulsePoint: the Insights overview
// omitted: MedicationComplianceSummary, HealthAlert, AlertLevel, nonEmpty: the Insights overview
// omitted: alerts, bmi, bmiClassification, bpMedicationCorrelation, bpMedicationScatterData: fields of the types named above
// omitted: category, compliance30, compliance7, continuityPct, danger, dataSpanDays: fields of the types named above
// omitted: dose, hasProvider: fields of the types named above
// omitted: id, info, level, medicationCount, medications, message, missed7: fields of the types named above
// omitted: mood, moodBpCorrelation, moodBpScatterData, moodPulseCorrelation, moodPulseScatterData, moodSummary: fields of the types named above
// omitted: moodWeightCorrelation, moodWeightScatterData, name, normal, obeseGradeI, obeseGradeII: fields of the types named above
// omitted: obeseGradeIII, overweight, pulse, skipped7, streak: fields of the types named above
// omitted: success, taken7, title, totalMeasurements, underweight, warning: fields of the types named above
