package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** The sums in `GET /api/insights/comprehensive`: what every metric did, and what goes along with what. */
@Serializable(with = ComprehensiveDigest.Serializer::class)
data class ComprehensiveDigest(
    val summaries: Map<String, MetricSummary>? = null,
    val bmi: Double? = null,
    val bmiClassification: BMIClassification? = null,
    val bpClassification: BPClassification? = null,
    /** Of the last 90 days. */
    val bpPctInTarget: Int? = null,
    val bpTargets: BPTargets? = null,
    val weightBpCorrelation: CorrelationStat? = null,
    /** The days behind [weightBpCorrelation]. */
    val scatterData: List<WeightBPPoint>? = null,
    val bpMedicationCorrelation: BPMedicationCorrelation? = null,
    val bpMedicationScatterData: List<BPCompliancePoint>? = null,
    val moodSummary: MetricSummary? = null,
    val moodBpCorrelation: CorrelationStat? = null,
    val moodBpScatterData: List<MoodBPPoint>? = null,
    val moodWeightCorrelation: CorrelationStat? = null,
    val moodWeightScatterData: List<MoodWeightPoint>? = null,
    val moodPulseCorrelation: CorrelationStat? = null,
    val moodPulseScatterData: List<MoodPulsePoint>? = null,
    val medications: List<MedicationComplianceSummary>? = null,
    val alerts: List<HealthAlert>? = null,
    val hasProvider: Boolean? = null,
    val dataSpanDays: Int? = null,
    val totalMeasurements: Int? = null,
) {
    /** Null when nothing at all was sent. The clouds of points alone are not something. */
    val nonEmpty: ComprehensiveDigest?
        get() = takeIf {
            listOf(
                bmi, bmiClassification, bpClassification, bpPctInTarget, bpTargets, weightBpCorrelation, bpMedicationCorrelation, moodSummary,
                moodBpCorrelation, moodWeightCorrelation, moodPulseCorrelation, hasProvider, dataSpanDays, totalMeasurements,
            ).any { it != null } || !summaries.isNullOrEmpty() ||
                listOf(scatterData, bpMedicationScatterData, medications, alerts).any { !it.isNullOrEmpty() }
        }

    /** Every field on its own: one that cannot be read is "not sent". */
    internal object Serializer : HandWrittenCodable<ComprehensiveDigest>("ComprehensiveDigest") {
        override fun init(c: KeyedDecodingContainer) = ComprehensiveDigest(
            // One it cannot read drops alone.
            summaries = tryOrNull { c.decodeIfPresent<Map<String, DigestLossyBox>>("summaries") }
                ?.mapNotNull { (key, box) -> box.value?.let { key to it } }?.toMap(),
            bmi = c.tryDecode<Double>("bmi"),
            bmiClassification = categoryWord(c, forKey = "bmiClassification")?.let { BMIClassification.normalise(it) },
            bpClassification = categoryWord(c, forKey = "bpClassification")?.let { BPClassification.normalise(it) },
            bpPctInTarget = whole(c, "bpPctInTarget"),
            bpTargets = tryOrNull { c.decodeIfPresent<BPTargets>("bpTargets") },
            weightBpCorrelation = tryOrNull { c.decodeIfPresent<CorrelationStat>("weightBpCorrelation") },
            scatterData = list(c, "scatterData"),
            bpMedicationCorrelation = c.tryDecode<BPMedicationCorrelation>("bpMedicationCorrelation"),
            bpMedicationScatterData = list(c, "bpMedicationScatterData"),
            moodSummary = c.tryDecode<MetricSummary>("moodSummary"),
            moodBpCorrelation = c.tryDecode<CorrelationStat>("moodBpCorrelation"),
            moodBpScatterData = list(c, "moodBpScatterData"),
            moodWeightCorrelation = c.tryDecode<CorrelationStat>("moodWeightCorrelation"),
            moodWeightScatterData = list(c, "moodWeightScatterData"),
            moodPulseCorrelation = c.tryDecode<CorrelationStat>("moodPulseCorrelation"),
            moodPulseScatterData = list(c, "moodPulseScatterData"),
            medications = list(c, "medications"),
            alerts = list(c, "alerts"),
            hasProvider = c.tryDecode<Boolean>("hasProvider"),
            dataSpanDays = whole(c, "dataSpanDays"),
            totalMeasurements = whole(c, "totalMeasurements"),
        )

        private inline fun <reified T : Any> list(c: KeyedDecodingContainer, key: String): List<T>? =
            if (!c.contains(key) || c.decodeNil(key)) null else tryOrNull { c.decodeLossyArray<T>(key) }

        private fun whole(c: KeyedDecodingContainer, key: String): Int? = c.tryDecode<Double>(key)?.takeIf { it.isFinite() }?.rounded()?.toInt()

        override fun encode(value: ComprehensiveDigest, c: KeyedEncodingContainer) = value.encodeFields(c)
    }

    /** Also the body of [AIInsightResponse], which is stored. */
    internal fun encodeFields(c: KeyedEncodingContainer) {
        c.encodeIfPresent(summaries, "summaries")
        c.encodeIfPresent(bmi, "bmi")
        c.encodeRawIfPresent(bmiClassification, "bmiClassification")
        c.encodeRawIfPresent(bpClassification, "bpClassification")
        c.encodeIfPresent(bpPctInTarget, "bpPctInTarget")
        c.encodeIfPresent(bpTargets, "bpTargets")
        c.encodeIfPresent(weightBpCorrelation, "weightBpCorrelation")
        c.encodeIfPresent(scatterData, "scatterData")
        c.encodeIfPresent(bpMedicationCorrelation, "bpMedicationCorrelation")
        c.encodeIfPresent(bpMedicationScatterData, "bpMedicationScatterData")
        c.encodeIfPresent(moodSummary, "moodSummary")
        c.encodeIfPresent(moodBpCorrelation, "moodBpCorrelation")
        c.encodeIfPresent(moodBpScatterData, "moodBpScatterData")
        c.encodeIfPresent(moodWeightCorrelation, "moodWeightCorrelation")
        c.encodeIfPresent(moodWeightScatterData, "moodWeightScatterData")
        c.encodeIfPresent(moodPulseCorrelation, "moodPulseCorrelation")
        c.encodeIfPresent(moodPulseScatterData, "moodPulseScatterData")
        c.encodeIfPresent(medications, "medications")
        c.encodeIfPresent(alerts, "alerts")
        c.encodeIfPresent(hasProvider, "hasProvider")
        c.encodeIfPresent(dataSpanDays, "dataSpanDays")
        c.encodeIfPresent(totalMeasurements, "totalMeasurements")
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

// MARK: - Body mass index and blood pressure

/** A category comes as a string, or as an object with a `category`. */
private fun categoryWord(c: KeyedDecodingContainer, forKey: String): String? {
    val raw = c.values[forKey]
    return ((raw as? JsonObject)?.get("category") ?: raw).stringValue
}

/** The category of the WHO. */
enum class BMIClassification(override val rawValue: String) : RawRepresentable {
    underweight("underweight"),
    normal("normal"),
    overweight("overweight"),
    obeseGradeI("obese_grade_i"),
    obeseGradeII("obese_grade_ii"),
    obeseGradeIII("obese_grade_iii"),

    /** Never read as normal. */
    unknown("unknown"),
    ;

    companion object {
        /** Also the words of the targets, "Obesity Grade I". */
        fun normalise(raw: String): BMIClassification = when (raw.lowercase().replace(" ", "_")) {
            "underweight" -> underweight
            "normal" -> normal
            "overweight" -> overweight
            "obese_grade_i", "obesity_grade_i", "obesity_grade_1" -> obeseGradeI
            "obese_grade_ii", "obesity_grade_ii", "obesity_grade_2" -> obeseGradeII
            "obese_grade_iii", "obesity_grade_iii", "obesity_grade_3" -> obeseGradeIII
            else -> unknown
        }
    }
}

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
        internal fun normalise(raw: String): BPClassification = when (raw.lowercase().replace(" ", "_").replace("-", "_")) {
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

/** With the number of medications for the blood pressure that count. */
@Serializable
data class BPMedicationCorrelation(val r: Double, val strength: CorrelationStrength? = null, val n: Int, val medicationCount: Int)

/** [continuityPct] is 0 to 100. */
@Serializable
data class BPCompliancePoint(val continuityPct: Double, val sysBP: Double)

@Serializable
data class MoodBPPoint(val mood: Double, val sysBP: Double)

@Serializable
data class MoodWeightPoint(val mood: Double, val weight: Double)

@Serializable
data class MoodPulsePoint(val mood: Double, val pulse: Double)

// MARK: - Medications and alerts

@Serializable
data class MedicationComplianceSummary(
    val id: String,
    val name: String,
    val dose: String? = null,
    /** The word of the server, any of them. */
    val category: String? = null,
    val compliance7: Double? = null,
    val compliance30: Double? = null,
    val streak: Int? = null,
    val taken7: Int? = null,
    val skipped7: Int? = null,
    val missed7: Int? = null,
)

@Serializable
data class HealthAlert(val level: AlertLevel, val title: String, val message: String) {
    val id: String
        get() = "${level.rawValue}-${title.hashCode()}"
}

@Serializable(with = AlertLevel.Serializer::class)
enum class AlertLevel(override val rawValue: String) : RawRepresentable {
    success("success"),

    /** Also a word this app does not know. */
    info("info"),
    warning("warning"),
    danger("danger"),
    ;

    object Serializer : TolerantServerEnum<AlertLevel>(entries, unknownFallback = info, wireVocabulary = "alert level") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}
