package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

enum class CycleInsightDisplay { hours, steps, bpm, milliseconds, kilograms, celsius, glucose, mood, unknown }

enum class CycleInsightConfidence { low, medium, high, unknown }

/** One metric in the second half of the cycle beside the first. */
@Serializable(with = CyclePhaseMetricRow.Serializer::class)
data class CyclePhaseMetricRow(
    val metricKey: String,
    val display: String,
    val lutealDays: Int,
    val follicularDays: Int,
    val lutealAvg: Double,
    val follicularAvg: Double,
    val delta: Double,
    val pValue: Double,
    val qValue: Double,
    val confidence: String,
) {
    val id: String
        get() = metricKey
    val displayValue: CycleInsightDisplay
        get() = when (display) {
            "hours" -> CycleInsightDisplay.hours
            "steps" -> CycleInsightDisplay.steps
            "bpm" -> CycleInsightDisplay.bpm
            "ms" -> CycleInsightDisplay.milliseconds
            "kg" -> CycleInsightDisplay.kilograms
            "celsius" -> CycleInsightDisplay.celsius
            "glucose" -> CycleInsightDisplay.glucose
            "mood" -> CycleInsightDisplay.mood
            else -> CycleInsightDisplay.unknown
        }
    val confidenceValue: CycleInsightConfidence
        get() = when (confidence) {
            "low" -> CycleInsightConfidence.low
            "medium" -> CycleInsightConfidence.medium
            "high" -> CycleInsightConfidence.high
            else -> CycleInsightConfidence.unknown
        }

    internal object Serializer : HandWrittenCodable<CyclePhaseMetricRow>("CyclePhaseMetricRow") {
        override fun init(c: KeyedDecodingContainer) = CyclePhaseMetricRow(
            metricKey = c.decodeIfPresent<String>("metricKey").orEmpty(),
            display = c.decodeIfPresent<String>("display") ?: "unknown",
            lutealDays = c.decodeIfPresent<Int>("lutealDays") ?: 0,
            follicularDays = c.decodeIfPresent<Int>("follicularDays") ?: 0,
            lutealAvg = c.decodeIfPresent<Double>("lutealAvg") ?: 0.0,
            follicularAvg = c.decodeIfPresent<Double>("follicularAvg") ?: 0.0,
            delta = c.decodeIfPresent<Double>("delta") ?: 0.0,
            pValue = c.decodeIfPresent<Double>("pValue") ?: 1.0,
            qValue = c.decodeIfPresent<Double>("qValue") ?: 1.0,
            confidence = c.decodeIfPresent<String>("confidence") ?: "unknown",
        )

        override fun encode(value: CyclePhaseMetricRow, c: KeyedEncodingContainer) {
            c.encode(value.metricKey, "metricKey")
            c.encode(value.display, "display")
            c.encode(value.lutealDays, "lutealDays")
            c.encode(value.follicularDays, "follicularDays")
            c.encode(value.lutealAvg, "lutealAvg")
            c.encode(value.follicularAvg, "follicularAvg")
            c.encode(value.delta, "delta")
            c.encode(value.pValue, "pValue")
            c.encode(value.qValue, "qValue")
            c.encode(value.confidence, "confidence")
        }
    }
}

@Serializable(with = CycleSymptomPhaseCounts.Serializer::class)
data class CycleSymptomPhaseCounts(val menstrual: Int = 0, val follicular: Int = 0, val ovulatory: Int = 0, val luteal: Int = 0) {
    operator fun get(phase: CyclePhaseValue): Int = when (phase) {
        CyclePredictionEngine.CyclePhase.menstrual -> menstrual
        CyclePredictionEngine.CyclePhase.follicular -> follicular
        CyclePredictionEngine.CyclePhase.ovulatory -> ovulatory
        CyclePredictionEngine.CyclePhase.luteal -> luteal
    }

    internal object Serializer : HandWrittenCodable<CycleSymptomPhaseCounts>("CycleSymptomPhaseCounts") {
        override fun init(c: KeyedDecodingContainer) = CycleSymptomPhaseCounts(
            menstrual = c.decodeIfPresent<Int>("MENSTRUAL") ?: 0,
            follicular = c.decodeIfPresent<Int>("FOLLICULAR") ?: 0,
            ovulatory = c.decodeIfPresent<Int>("OVULATORY") ?: 0,
            luteal = c.decodeIfPresent<Int>("LUTEAL") ?: 0,
        )

        override fun encode(value: CycleSymptomPhaseCounts, c: KeyedEncodingContainer) {
            c.encode(value.menstrual, "MENSTRUAL")
            c.encode(value.follicular, "FOLLICULAR")
            c.encode(value.ovulatory, "OVULATORY")
            c.encode(value.luteal, "LUTEAL")
        }
    }
}

/** In which phase a symptom comes most. */
@Serializable(with = CycleSymptomPhasePattern.Serializer::class)
data class CycleSymptomPhasePattern(val symptomKey: String, val counts: CycleSymptomPhaseCounts, val total: Int, val topPhase: String, val topShare: Double) {
    val id: String
        get() = symptomKey
    val topPhaseValue: CyclePhaseValue?
        get() = CyclePredictionEngine.CyclePhase.entries.fromRawValue(topPhase)

    internal object Serializer : HandWrittenCodable<CycleSymptomPhasePattern>("CycleSymptomPhasePattern") {
        override fun init(c: KeyedDecodingContainer) = CycleSymptomPhasePattern(
            symptomKey = c.decodeIfPresent<String>("symptomKey").orEmpty(),
            counts = c.decodeIfPresent<CycleSymptomPhaseCounts>("counts") ?: CycleSymptomPhaseCounts(),
            total = c.decodeIfPresent<Int>("total") ?: 0,
            topPhase = c.decodeIfPresent<String>("topPhase").orEmpty(),
            topShare = c.decodeIfPresent<Double>("topShare") ?: 0.0,
        )

        override fun encode(value: CycleSymptomPhasePattern, c: KeyedEncodingContainer) {
            c.encode(value.symptomKey, "symptomKey")
            c.encode(value.counts, "counts")
            c.encode(value.total, "total")
            c.encode(value.topPhase, "topPhase")
            c.encode(value.topShare, "topShare")
        }
    }
}

@Serializable(with = CycleInsightsContrast.Serializer::class)
data class CycleInsightsContrast(val high: String = "LUTEAL", val low: String = "FOLLICULAR") {
    internal object Serializer : HandWrittenCodable<CycleInsightsContrast>("CycleInsightsContrast") {
        override fun init(c: KeyedDecodingContainer) =
            CycleInsightsContrast(high = c.decodeIfPresent<String>("high") ?: "LUTEAL", low = c.decodeIfPresent<String>("low") ?: "FOLLICULAR")

        override fun encode(value: CycleInsightsContrast, c: KeyedEncodingContainer) {
            c.encode(value.high, "high")
            c.encode(value.low, "low")
        }
    }
}

/** `GET /api/cycle/insights` */
@Serializable(with = CycleInsightsDTO.Serializer::class)
data class CycleInsightsDTO(
    val rows: List<CyclePhaseMetricRow>,
    val headline: CyclePhaseMetricRow?,
    val symptomPatterns: List<CycleSymptomPhasePattern>,
    val contrast: CycleInsightsContrast,
    val windowDays: Int,
    val cyclesObserved: Int,
) {
    val isLearning: Boolean
        get() = rows.isEmpty() && symptomPatterns.isEmpty()

    internal object Serializer : HandWrittenCodable<CycleInsightsDTO>("CycleInsightsDTO") {
        override fun init(c: KeyedDecodingContainer) = CycleInsightsDTO(
            rows = c.decodeIfPresent<List<CyclePhaseMetricRow>>("rows").orEmpty(),
            headline = c.decodeIfPresent<CyclePhaseMetricRow>("headline"),
            symptomPatterns = c.decodeIfPresent<List<CycleSymptomPhasePattern>>("symptomPatterns").orEmpty(),
            contrast = c.decodeIfPresent<CycleInsightsContrast>("contrast") ?: CycleInsightsContrast(),
            windowDays = c.decodeIfPresent<Int>("windowDays") ?: 365,
            cyclesObserved = c.decodeIfPresent<Int>("cyclesObserved") ?: 0,
        )

        override fun encode(value: CycleInsightsDTO, c: KeyedEncodingContainer) {
            c.encode(value.rows, "rows")
            c.encodeIfPresent(value.headline, "headline")
            c.encode(value.symptomPatterns, "symptomPatterns")
            c.encode(value.contrast, "contrast")
            c.encode(value.windowDays, "windowDays")
            c.encode(value.cyclesObserved, "cyclesObserved")
        }
    }
}
// omitted: lagged: links between a day and the next one; no page of the cycle shows them on iOS either
