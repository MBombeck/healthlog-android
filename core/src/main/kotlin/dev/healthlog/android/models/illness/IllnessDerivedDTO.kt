package dev.healthlog.android.models.illness

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

// The findings of the server: how far the body stood from the person's own
// usual, when each value came back, and the summary over all episodes. No
// baseline, deviation or gap is computed here.

@Serializable(with = IllnessDerivedStatus.Serializer::class)
enum class IllnessDerivedStatus(override val rawValue: String) : RawRepresentable {
    ok("ok"),
    insufficient("insufficient"),
    ;

    object Serializer : TolerantServerEnum<IllnessDerivedStatus>(entries, unknownFallback = insufficient, wireVocabulary = "illness derived status")
}

@Serializable(with = IllnessDeviationDirection.Serializer::class)
enum class IllnessDeviationDirection(override val rawValue: String) : RawRepresentable {
    above("above"),
    below("below"),

    /** Shown without a sign: a direction nobody named must not become "above". */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<IllnessDeviationDirection>(entries, unknownFallback = unknown, wireVocabulary = "illness deviation direction")
}

/** How far a value stood from its usual on a day, in robust standard deviations. */
@Serializable(with = IllnessVitalDeviation.Serializer::class)
data class IllnessVitalDeviation(
    val type: String,
    val day: String,
    val value: Double,
    val baselineCenter: Double,
    val deviationSd: Double,
    val direction: IllnessDeviationDirection,
    val adverse: Boolean,
) {
    val id: String
        get() = "$type|$day"

    internal object Serializer : HandWrittenCodable<IllnessVitalDeviation>("IllnessVitalDeviation") {
        override fun init(c: KeyedDecodingContainer) = IllnessVitalDeviation(
            type = c.decodeIfPresent<String>("type") ?: "",
            day = c.decodeIfPresent<String>("day") ?: "",
            value = c.decodeIfPresent<Double>("value") ?: 0.0,
            baselineCenter = c.decodeIfPresent<Double>("baselineCenter") ?: 0.0,
            deviationSd = c.decodeIfPresent<Double>("deviationSd") ?: 0.0,
            direction = c.decodeIfPresent<IllnessDeviationDirection>("direction") ?: IllnessDeviationDirection.unknown,
            adverse = c.decodeIfPresent<Boolean>("adverse") ?: false,
        )
    }
}

/** The first day a value was back in its band. */
@Serializable(with = IllnessVitalReturn.Serializer::class)
data class IllnessVitalReturn(
    val type: String,
    val returnedDay: String?,
    /** Days after the person felt better. */
    val gapDays: Double?,
) {
    val id: String
        get() = type

    internal object Serializer : HandWrittenCodable<IllnessVitalReturn>("IllnessVitalReturn") {
        override fun init(c: KeyedDecodingContainer) = IllnessVitalReturn(
            type = c.decodeIfPresent<String>("type") ?: "",
            returnedDay = c.decodeIfPresent<String>("returnedDay"),
            gapDays = c.decodeIfPresent<Double>("gapDays"),
        )
    }
}

/** A pattern in the person's own values worth a word with their doctor. */
@Serializable(with = IllnessRedFlag.Serializer::class)
data class IllnessRedFlag(val type: String, val reason: String, val worstValue: Double, val days: Int) {
    val id: String
        get() = "$type|$reason"

    internal object Serializer : HandWrittenCodable<IllnessRedFlag>("IllnessRedFlag") {
        override fun init(c: KeyedDecodingContainer) = IllnessRedFlag(
            type = c.decodeIfPresent<String>("type") ?: "",
            reason = c.decodeIfPresent<String>("reason") ?: "",
            worstValue = c.decodeIfPresent<Double>("worstValue") ?: 0.0,
            days = c.decodeIfPresent<Int>("days") ?: 0,
        )
    }
}

/** Sleep during the episode beside the usual, as an observation. */
@Serializable(with = IllnessSleepContext.Serializer::class)
data class IllnessSleepContext(
    val baselineMeanMinutes: Double,
    val episodeMeanMinutes: Double,
    /** Above zero: more than usual. */
    val deltaMinutes: Double,
    val nightsCounted: Int,
) {
    internal object Serializer : HandWrittenCodable<IllnessSleepContext>("IllnessSleepContext") {
        override fun init(c: KeyedDecodingContainer) = IllnessSleepContext(
            baselineMeanMinutes = c.decodeIfPresent<Double>("baselineMeanMinutes") ?: 0.0,
            episodeMeanMinutes = c.decodeIfPresent<Double>("episodeMeanMinutes") ?: 0.0,
            deltaMinutes = c.decodeIfPresent<Double>("deltaMinutes") ?: 0.0,
            nightsCounted = c.decodeIfPresent<Int>("nightsCounted") ?: 0,
        )
    }
}

@Serializable(with = IllnessCorrelationValue.Serializer::class)
data class IllnessCorrelationValue(
    val episodeId: String,
    val preOnset: List<IllnessVitalDeviation>,
    val nadir: List<IllnessVitalDeviation>,
    val returns: List<IllnessVitalReturn>,
    val recoveryGapDays: Double?,
    val feltBetterDay: String?,
    /** The value that came back last. */
    val gapDriverType: String?,
    val redFlags: List<IllnessRedFlag>,
    val sleepContext: IllnessSleepContext?,
) {
    internal object Serializer : HandWrittenCodable<IllnessCorrelationValue>("IllnessCorrelationValue") {
        override fun init(c: KeyedDecodingContainer) = IllnessCorrelationValue(
            episodeId = c.decodeIfPresent<String>("episodeId") ?: "",
            preOnset = c.decodeIfPresent<List<IllnessVitalDeviation>>("preOnset") ?: emptyList(),
            nadir = c.decodeIfPresent<List<IllnessVitalDeviation>>("nadir") ?: emptyList(),
            returns = c.decodeIfPresent<List<IllnessVitalReturn>>("returns") ?: emptyList(),
            recoveryGapDays = c.decodeIfPresent<Double>("recoveryGapDays"),
            feltBetterDay = c.decodeIfPresent<String>("feltBetterDay"),
            gapDriverType = c.decodeIfPresent<String>("gapDriverType"),
            redFlags = c.decodeIfPresent<List<IllnessRedFlag>>("redFlags") ?: emptyList(),
            sleepContext = c.decodeIfPresent<IllnessSleepContext>("sleepContext"),
        )
    }
}

@Serializable(with = IllnessCoverage.Serializer::class)
data class IllnessCoverage(val requiredInputs: Int, val presentInputs: Int, val historyDays: Int, val missing: List<String>) {
    internal object Serializer : HandWrittenCodable<IllnessCoverage>("IllnessCoverage") {
        override fun init(c: KeyedDecodingContainer) = IllnessCoverage(
            requiredInputs = c.decodeIfPresent<Int>("requiredInputs") ?: 0,
            presentInputs = c.decodeIfPresent<Int>("presentInputs") ?: 0,
            historyDays = c.decodeIfPresent<Int>("historyDays") ?: 0,
            missing = c.decodeIfPresent<List<String>>("missing") ?: emptyList(),
        )
    }
}

@Serializable(with = IllnessConfidence.Serializer::class)
data class IllnessConfidence(val score: Double, val band: String) {
    internal object Serializer : HandWrittenCodable<IllnessConfidence>("IllnessConfidence") {
        override fun init(c: KeyedDecodingContainer) =
            IllnessConfidence(score = c.decodeIfPresent<Double>("score") ?: 0.0, band = c.decodeIfPresent<String>("band") ?: "")
    }
}

@Serializable(with = IllnessProvenance.Serializer::class)
data class IllnessProvenance(val inputs: List<String>, val source: String, val windowDays: Int, val computedAt: String) {
    internal object Serializer : HandWrittenCodable<IllnessProvenance>("IllnessProvenance") {
        override fun init(c: KeyedDecodingContainer) = IllnessProvenance(
            inputs = c.decodeIfPresent<List<String>>("inputs") ?: emptyList(),
            source = c.decodeIfPresent<String>("source") ?: "",
            windowDays = c.decodeIfPresent<Int>("windowDays") ?: 0,
            computedAt = c.decodeIfPresent<String>("computedAt") ?: "",
        )
    }
}

/** `GET /api/illness/episodes/{id}/correlation`. [value] only stands with `ok`. */
@Serializable(with = IllnessCorrelationDTO.Serializer::class)
data class IllnessCorrelationDTO(
    val episodeId: String,
    val status: IllnessDerivedStatus,
    val value: IllnessCorrelationValue?,
    val coverage: IllnessCoverage,
    val confidence: IllnessConfidence?,
    val provenance: IllnessProvenance,
    val reason: String?,
) {
    internal object Serializer : HandWrittenCodable<IllnessCorrelationDTO>("IllnessCorrelationDTO") {
        override fun init(c: KeyedDecodingContainer) = IllnessCorrelationDTO(
            episodeId = c.decodeIfPresent<String>("episodeId") ?: "",
            status = c.decodeIfPresent<IllnessDerivedStatus>("status") ?: IllnessDerivedStatus.insufficient,
            value = c.decodeIfPresent<IllnessCorrelationValue>("value"),
            coverage = c.decodeIfPresent<IllnessCoverage>("coverage")
                ?: IllnessCoverage(requiredInputs = 0, presentInputs = 0, historyDays = 0, missing = emptyList()),
            confidence = c.decodeIfPresent<IllnessConfidence>("confidence"),
            provenance = c.decodeIfPresent<IllnessProvenance>("provenance")
                ?: IllnessProvenance(inputs = emptyList(), source = "", windowDays = 0, computedAt = ""),
            reason = c.decodeIfPresent<String>("reason"),
        )
    }
}

/** `GET /api/illness/insights`: the look back over every episode. */
@Serializable(with = IllnessInsightsDTO.Serializer::class)
data class IllnessInsightsDTO(
    val windowDays: Int,
    val episodeCount: Int,
    val resolvedCount: Int,
    /** Null while there are too few episodes to say anything. */
    val typicalRecoveryGapDays: Double?,
    val gapSampleSize: Int,
    /** By `YYYY-MM`. */
    val byMonth: Map<String, Int>,
    val byType: Map<String, Int>,
    val gapDriverType: String?,
) {
    internal object Serializer : HandWrittenCodable<IllnessInsightsDTO>("IllnessInsightsDTO") {
        override fun init(c: KeyedDecodingContainer) = IllnessInsightsDTO(
            windowDays = c.decodeIfPresent<Int>("windowDays") ?: 0,
            episodeCount = c.decodeIfPresent<Int>("episodeCount") ?: 0,
            resolvedCount = c.decodeIfPresent<Int>("resolvedCount") ?: 0,
            typicalRecoveryGapDays = c.decodeIfPresent<Double>("typicalRecoveryGapDays"),
            gapSampleSize = c.decodeIfPresent<Int>("gapSampleSize") ?: 0,
            byMonth = c.decodeIfPresent<Map<String, Int>>("byMonth") ?: emptyMap(),
            byType = c.decodeIfPresent<Map<String, Int>>("byType") ?: emptyMap(),
            gapDriverType = c.decodeIfPresent<String>("gapDriverType"),
        )
    }
}
