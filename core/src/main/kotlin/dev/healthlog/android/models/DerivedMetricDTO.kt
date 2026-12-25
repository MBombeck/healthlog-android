package dev.healthlog.android.models

import dev.healthlog.android.cache.EmptyCacheAnswer
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * One metric the server derives from the readings, `GET /api/insights/derived`:
 * a score, a band, an age. It says how much stands behind it, and without a
 * value it says why.
 */
@Serializable(with = DerivedMetricDTO.Serializer::class)
data class DerivedMetricDTO(
    val metric: String,
    /** `ok` or `insufficient`. Any other word is no answer either. */
    val status: String,
    val value: Value?,
    /** There on both ways, so a page can say how many days are still missing. */
    val coverage: Coverage,
    val confidence: Confidence?,
    val provenance: Provenance,
    val reason: String?,
    val assessment: Assessment? = null,
    /** The server is working out today's value. */
    val revalidating: Boolean? = null,
    val shortLabel: String? = null,
) : EmptyCacheAnswer {
    val isOK: Boolean
        get() = status == "ok"

    /** Why the score is what it is, in the words of the server. */
    @Serializable
    data class Assessment(val text: String, val source: String? = null, val updatedAt: WireDate? = null)

    @Serializable
    data class Coverage(val requiredInputs: Int, val presentInputs: Int, val historyDays: Int, val missing: List<String>)

    @Serializable
    data class Confidence(val score: Int, val band: String)

    @Serializable
    data class Provenance(val inputs: List<String>, val source: String, val windowDays: Int, val computedAt: WireDate)

    /** One part of a score. [gap] says why a part of the sleep score is held back. */
    @Serializable
    data class Contributor(
        val key: String,
        val value: Double? = null,
        /** Nothing for a part that only takes points off. */
        val weight: Double = 0.0,
        val gap: String? = null,
        /** The name of the part in the language of the answer, for a key this version cannot name. */
        val label: String? = null,
    )

    /** Where one vital sign stands today against its own usual band. */
    @Serializable
    data class VitalDeviation(
        val type: String,
        val value: Double,
        val center: Double,
        val low: Double,
        val high: Double,
        val outside: Boolean,
        /** `above`, `below` or `in`. */
        val direction: String,
    )

    /** The fields of every kind of metric in one. Each metric fills its own. */
    @Serializable
    data class Value(
        // Scores
        val score: Double? = null,
        val trendDelta: Double? = null,
        val band: String? = null,
        // A usual band
        val center: Double? = null,
        val low: Double? = null,
        val high: Double? = null,
        val baselineLow: Double? = null,
        val baselineHigh: Double? = null,
        // Ages
        val fitnessAgeDeltaYears: Double? = null,
        val deltaYears: Double? = null,
        val vo2Max: Double? = null,
        val vascularAge: Double? = null,
        val referenceBand: ReferenceBand? = null,
        // The parts of a score: readiness names them components, sleep subScores
        val components: List<Contributor>? = null,
        val subScores: List<Contributor>? = null,
        val rhythmNights: Int? = null,
        val rhythmMinNights: Int? = null,
        // Today against the usual day, see SameTimeBaseline
        val type: String? = null,
        val unit: String? = null,
        val timezone: String? = null,
        val dateKey: String? = null,
        val asOfHour: Int? = null,
        val todayValue: Double? = null,
        val typicalValue: Double? = null,
        val typicalLow: Double? = null,
        val typicalHigh: Double? = null,
        val delta: Double? = null,
        val percentOfTypical: Int? = null,
        val todayCurve: List<Double>? = null,
        val typicalCurve: List<Double>? = null,
        val baselineDays: Int? = null,
        val windowDays: Int? = null,
        val mode: String? = null,
        val dayRangeReached: String? = null,
        val source: String? = null,
        val updatedAt: String? = null,
        // Several vital signs outside their band on one day
        val fired: Boolean? = null,
        val vitals: List<VitalDeviation>? = null,
        val contributing: List<VitalDeviation>? = null,
        val illnessExplained: Boolean? = null,
        /** The oldest day that counts. */
        val asOfDay: String? = null,
        /** False: the score is of an earlier day. */
        val fresh: Boolean? = null,
        /** The day of waking of the night that was scored. */
        val night: String? = null,
        /** Oldest first. */
        val series: List<Double>? = null,
        /** The number of the device itself, on its scale. */
        val device: DeviceReading? = null,
        /** `estimate` or `device`. */
        val origin: WireToken? = null,
        val deviceSource: WireToken? = null,
        val shortLabel: WireToken? = null,
    ) {
        @Serializable
        data class DeviceReading(val value: Double, val scaleMax: Double)

        @Serializable
        data class ReferenceBand(val low: Double, val high: Double)

        val restsOnDay: String?
            get() = asOfDay ?: night

        val contributors: List<Contributor>?
            get() = components ?: subScores
    }

    /** A word that came later. Anything but a text is no word, and never costs the answer. */
    @Serializable(with = WireToken.Serializer::class)
    data class WireToken(val raw: String?) {
        internal object Serializer : KSerializer<WireToken> {
            override val descriptor: SerialDescriptor = buildClassSerialDescriptor("DerivedMetricDTO.WireToken")

            override fun deserialize(decoder: Decoder) = WireToken((decoder as JsonDecoder).decodeJsonElement().stringValue)

            override fun serialize(encoder: Encoder, value: WireToken) =
                (encoder as JsonEncoder).encodeJsonElement(value.raw?.let { JsonPrimitive(it) } ?: JsonNull)
        }
    }

    /** From `DerivedBatchDTO.swift`: not yet the answer of today, so its row is old at once and the next opening asks again. */
    val awaitsTodaysScore: Boolean
        get() = when {
            revalidating == true -> true
            metric !in compositeScoreIDs -> false
            else -> value?.fresh == false || value?.score == null
        }

    override val isEmptyAnswer: Boolean
        get() = awaitsTodaysScore

    internal object Serializer : HandWrittenCodable<DerivedMetricDTO>("DerivedMetricDTO") {
        override fun init(c: KeyedDecodingContainer) = DerivedMetricDTO(
            metric = c.decode<String>("metric"),
            status = c.decode<String>("status"),
            value = c.decodeIfPresent<Value>("value"),
            coverage = c.decode<Coverage>("coverage"),
            confidence = c.decodeIfPresent<Confidence>("confidence"),
            provenance = c.decode<Provenance>("provenance"),
            reason = c.decodeIfPresent<String>("reason"),
            assessment = c.decodeIfPresent<Assessment>("assessment"),
            revalidating = c.decodeIfPresent<Boolean>("revalidating"),
            shortLabel = c.tryDecode<String>("shortLabel"),
        )

        override fun encode(value: DerivedMetricDTO, c: KeyedEncodingContainer) {
            c.encode(value.metric, "metric")
            c.encode(value.status, "status")
            c.encodeIfPresent(value.value, "value")
            c.encode(value.coverage, "coverage")
            c.encodeIfPresent(value.confidence, "confidence")
            c.encode(value.provenance, "provenance")
            c.encodeIfPresent(value.reason, "reason")
            c.encodeIfPresent(value.assessment, "assessment")
            c.encodeIfPresent(value.revalidating, "revalidating")
            c.encodeIfPresent(value.shortLabel, "shortLabel")
        }
    }

    companion object {
        /** The scores the overview draws as rings. */
        val compositeScoreIDs: Set<String> = setOf("READINESS", "SLEEP_SCORE", "RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE")
    }
}
