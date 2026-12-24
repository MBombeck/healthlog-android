package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.StringValueSerializer
import dev.healthlog.android.util.encodeDateIfPresent
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.unlessBlank
import java.time.Instant
import kotlinx.serialization.Serializable

/** The health score of `GET /api/dashboard/snapshot`. Everything but the number may be missing or broken without costing it. */
@Serializable(with = HealthScore.Serializer::class)
data class HealthScore(
    val score: Int,
    val band: HealthScoreBand?,
    /** Against last week. Null whenever [deltaReason] says why. */
    val delta: Int?,
    val confidence: HealthScoreConfidence? = null,
    /** What stands behind the number. */
    val composition: List<HealthScorePillar>? = null,
    /** The person chose what counts. */
    val configured: Boolean? = null,
    val deltaReason: HealthScoreDeltaReason? = null,
    val scoreVersion: Int? = null,
    /** The part that pulls the band below that of the number, its own band, and the line of the server that names it. */
    val bandSetter: HealthScorePillar? = null,
    /** Frames the number while somebody is ill, never changes it. */
    val restMode: RestModeAnnotation? = null,
    val scoreBasis: HealthScoreBasis? = null,
    val compositionNotice: HealthScoreCompositionNotice? = null,
    val tension: HealthScoreTension? = null,
    val bandSetterBand: HealthScoreBand? = null,
    val bandSetterLine: String? = null,
    /** Every part that was looked at, with its value or the reason it did not count. */
    val pillars: List<SnapshotScorePillar>? = null,
    val numberBand: HealthScoreBand? = null,
    val shortLabel: String? = null,
) {
    /** The band of every place that does not show [bandSetterLine]. */
    val displayBand: HealthScoreBand?
        get() = HealthScoreBand.worse(band, bandSetterBand)

    /** The band of the ring where the line stands under it. */
    val ringBand: HealthScoreBand?
        get() = numberBand ?: band

    /** The way of measuring moved, not the person: no story about the change. */
    val suppressesDeltaNarrative: Boolean
        get() = deltaReason != null

    val narratableDelta: Int?
        get() = if (suppressesDeltaNarrative) null else delta

    val activeRestMode: RestModeAnnotation?
        get() = restMode?.takeIf { it.active }

    /** False also when the server does not say. */
    val runsOnChosenComposition: Boolean
        get() = configured == true

    internal object Serializer : HandWrittenCodable<HealthScore>("HealthScore") {
        override fun init(c: KeyedDecodingContainer) = HealthScore(
            score = c.decode<Int>("score"),
            band = c.tryDecode<String>("band")?.let { HealthScoreBand.of(it) },
            delta = c.decodeIfPresent<Int>("delta"),
            confidence = c.tryDecode<HealthScoreConfidence>("confidence"),
            composition = c.tryDecode<List<HealthScorePillar>>("composition"),
            configured = c.tryDecode<Boolean>("configured"),
            deltaReason = c.tryDecode<HealthScoreDeltaReason>("deltaReason"),
            scoreVersion = c.tryDecode<Int>("scoreVersion"),
            bandSetter = c.tryDecode<HealthScorePillar>("bandSetter"),
            restMode = c.tryDecode<RestModeAnnotation>("restMode"),
            scoreBasis = c.tryDecode<HealthScoreBasis>("scoreBasis"),
            compositionNotice = c.tryDecode<HealthScoreCompositionNotice>("compositionNotice"),
            tension = c.tryDecode<HealthScoreTension>("tension"),
            bandSetterBand = c.tryDecode<String>("bandSetterBand")?.let { HealthScoreBand.of(it) },
            bandSetterLine = c.tryDecode<String>("bandSetterLine")?.unlessBlank(),
            pillars = if (!c.contains("pillars") || c.decodeNil("pillars")) null
            else tryOrNull { c.decodeLossyArray<SnapshotScorePillar>("pillars") },
            numberBand = c.tryDecode<String>("numberBand")?.let { HealthScoreBand.of(it) },
            shortLabel = c.tryDecode<String>("shortLabel"),
        )

        override fun encode(value: HealthScore, c: KeyedEncodingContainer) {
            c.encode(value.score, "score")
            c.encodeRawIfPresent(value.band, "band")
            c.encodeIfPresent(value.delta, "delta")
            c.encodeIfPresent(value.confidence, "confidence")
            c.encodeIfPresent(value.composition, "composition")
            c.encodeIfPresent(value.configured, "configured")
            c.encodeIfPresent(value.deltaReason, "deltaReason")
            c.encodeIfPresent(value.scoreVersion, "scoreVersion")
            c.encodeIfPresent(value.bandSetter, "bandSetter")
            c.encodeIfPresent(value.restMode, "restMode")
            c.encodeIfPresent(value.scoreBasis, "scoreBasis")
            c.encodeIfPresent(value.compositionNotice, "compositionNotice")
            c.encodeIfPresent(value.tension, "tension")
            c.encodeRawIfPresent(value.bandSetterBand, "bandSetterBand")
            c.encodeIfPresent(value.bandSetterLine, "bandSetterLine")
            c.encodeIfPresent(value.pillars, "pillars")
            c.encodeRawIfPresent(value.numberBand, "numberBand")
            c.encodeIfPresent(value.shortLabel, "shortLabel")
        }
    }
}

/** How many areas of health the score rests on, and how many the method recommends. */
@Serializable
data class HealthScoreBasis(val domains: Int, val recommended: Int, val tier: Tier, val physiological: Boolean) {
    @Serializable(with = Tier.Serializer::class)
    enum class Tier(override val rawValue: String) : RawRepresentable {
        full("full"), partial("partial"), minimal("minimal"), unknown("unknown");

        object Serializer : TolerantServerEnum<Tier>(entries, unknownFallback = unknown, wireVocabulary = "health score basis tier")
    }

    val isNarrow: Boolean
        get() = tier == Tier.partial || tier == Tier.minimal
}

/** Which parts came and went since the last day. The server remembers that it was read. */
@Serializable
data class HealthScoreCompositionNotice(
    val itemKey: String,
    val left: List<HealthScorePillar>,
    val joined: List<HealthScorePillar>,
    val dismissed: Boolean,
) {
    val isShowable: Boolean
        get() = !dismissed && !(left.isEmpty() && joined.isEmpty())
}

/** From good to bad, so the order is the severity. */
enum class HealthScoreBand(override val rawValue: String) : RawRepresentable {
    green("green"), yellow("yellow"), red("red");

    companion object {
        /** Null for a word this app does not know, whatever its case. */
        fun of(raw: String): HealthScoreBand? = entries.fromRawValue(raw.lowercase())

        /** A missing one never makes the other lighter. */
        fun worse(lhs: HealthScoreBand?, rhs: HealthScoreBand?): HealthScoreBand? = listOfNotNull(lhs, rhs).maxOrNull()

        /** The same for the words of the digest. */
        fun worse(raw: String?, other: String?): HealthScoreBand? = worse(raw?.let(::of), other?.let(::of))
    }
}

@Serializable(with = HealthScoreConfidence.Serializer::class)
data class HealthScoreConfidence(val score: Int, val band: HealthScoreConfidenceBand) {
    internal object Serializer : HandWrittenCodable<HealthScoreConfidence>("HealthScoreConfidence") {
        override fun init(c: KeyedDecodingContainer) = HealthScoreConfidence(
            score = c.decode<Int>("score"),
            band = c.decodeIfPresent<HealthScoreConfidenceBand>("band") ?: HealthScoreConfidenceBand.Unknown(""),
        )

        override fun encode(value: HealthScoreConfidence, c: KeyedEncodingContainer) {
            c.encode(value.score, "score")
            c.encode(value.band, "band")
        }
    }
}

@Serializable(with = HealthScoreConfidenceBand.Serializer::class)
sealed class HealthScoreConfidenceBand(val rawValue: String) {
    data object High : HealthScoreConfidenceBand("high")
    data object Medium : HealthScoreConfidenceBand("medium")
    data object Low : HealthScoreConfidenceBand("low")
    data object Draft : HealthScoreConfidenceBand("draft")

    /** Shown as unknown, never as one of the others. */
    data class Unknown(val raw: String) : HealthScoreConfidenceBand(raw)

    internal object Serializer : StringValueSerializer<HealthScoreConfidenceBand>("HealthScoreConfidenceBand", { it.rawValue }, { of(it) })

    companion object {
        fun of(rawValue: String): HealthScoreConfidenceBand =
            listOf(High, Medium, Low, Draft).firstOrNull { it.rawValue == rawValue.lowercase() } ?: Unknown(rawValue)
    }
}

/** [label] and [reason] come in the language of the reader and are shown as sent. Branch on [reasonCode] alone. */
@Serializable(with = SnapshotScorePillar.Serializer::class)
data class SnapshotScorePillar(
    val id: String,
    val label: String?,
    /** 0 to 100. Null: it did not count. */
    val value: Double?,
    val reason: String?,
    val reasonCode: String?,
    /** Its share of the score, 0 to 1. */
    val weight: Double? = null,
    val band: String? = null,
) {
    internal object Serializer : HandWrittenCodable<SnapshotScorePillar>("SnapshotScorePillar") {
        override fun init(c: KeyedDecodingContainer) = SnapshotScorePillar(
            id = c.decode<String>("id"),
            label = c.decodeIfPresent<String>("label"),
            value = c.decodeIfPresent<Double>("value"),
            reason = c.decodeIfPresent<String>("reason"),
            reasonCode = c.decodeIfPresent<String>("reasonCode"),
            weight = c.tryDecode<Double>("weight"),
            band = c.tryDecode<String>("band"),
        )

        override fun encode(value: SnapshotScorePillar, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeIfPresent(value.label, "label")
            c.encodeIfPresent(value.value, "value")
            c.encodeIfPresent(value.reason, "reason")
            c.encodeIfPresent(value.reasonCode, "reasonCode")
            c.encodeIfPresent(value.weight, "weight")
            c.encodeIfPresent(value.band, "band")
        }
    }
}

/** What the score is made of. */
@Serializable(with = HealthScorePillar.Serializer::class)
sealed class HealthScorePillar(val rawValue: String) {
    data object BloodPressure : HealthScorePillar("BLOOD_PRESSURE")
    data object Glycaemia : HealthScorePillar("GLYCAEMIA")
    data object Activity : HealthScorePillar("ACTIVITY")
    data object Sleep : HealthScorePillar("SLEEP")
    data object Adiposity : HealthScorePillar("ADIPOSITY")
    data object Wellbeing : HealthScorePillar("WELLBEING")

    /** Stands only in old scores. The server refuses it in a write. */
    data object Fitness : HealthScorePillar("FITNESS")
    data object Lipids : HealthScorePillar("LIPIDS")
    data class Unknown(val raw: String) : HealthScorePillar(raw)

    internal object Serializer : StringValueSerializer<HealthScorePillar>("HealthScorePillar", { it.rawValue }, { of(it) })

    companion object {
        /** What can be chosen, in the order of the server. */
        val known: List<HealthScorePillar>
            get() = listOf(BloodPressure, Glycaemia, Activity, Sleep, Adiposity, Wellbeing, Lipids)

        val retired: Set<HealthScorePillar>
            get() = setOf(Fitness)

        fun of(rawValue: String): HealthScorePillar = (known + retired).firstOrNull { it.rawValue == rawValue } ?: Unknown(rawValue)
    }
}

/** Why there is no change against last week. */
@Serializable(with = HealthScoreDeltaReason.Serializer::class)
sealed class HealthScoreDeltaReason(val rawValue: String) {
    data object AlgorithmChanged : HealthScoreDeltaReason("algorithm_changed")
    data object ConfigChanged : HealthScoreDeltaReason("config_changed")
    data object CompositionChanged : HealthScoreDeltaReason("composition_changed")
    data object FirstEligibilityWindow : HealthScoreDeltaReason("first_eligibility_window")
    data object BelowNoiseFloor : HealthScoreDeltaReason("below_noise_floor")
    data object NoPreviousWindow : HealthScoreDeltaReason("no_previous_window")
    data object NoCurrentScore : HealthScoreDeltaReason("no_current_score")
    data class Unknown(val raw: String) : HealthScoreDeltaReason(raw)

    /** It is about the measuring and not about the person. */
    val isMeasurementArtefact: Boolean
        get() = when (this) {
            AlgorithmChanged, ConfigChanged, CompositionChanged, FirstEligibilityWindow, BelowNoiseFloor -> true
            NoPreviousWindow, NoCurrentScore, is Unknown -> false
        }

    internal object Serializer : StringValueSerializer<HealthScoreDeltaReason>("HealthScoreDeltaReason", { it.rawValue }, { of(it) })

    companion object {
        fun of(rawValue: String): HealthScoreDeltaReason = listOf(
            AlgorithmChanged, ConfigChanged, CompositionChanged, FirstEligibilityWindow, BelowNoiseFloor, NoPreviousWindow, NoCurrentScore,
        ).firstOrNull { it.rawValue == rawValue } ?: Unknown(rawValue)
    }
}

/** Somebody is ill: the score is said with that, never changed by it. */
@Serializable(with = RestModeAnnotation.Serializer::class)
data class RestModeAnnotation(val active: Boolean, val since: Instant?, val episodeCount: Int) {
    internal object Serializer : HandWrittenCodable<RestModeAnnotation>("RestModeAnnotation") {
        override fun init(c: KeyedDecodingContainer) = RestModeAnnotation(
            active = c.tryDecode<Boolean>("active") ?: false,
            since = tryOrNull { c.decodeDateIfPresent("since") },
            episodeCount = c.tryDecode<Int>("episodeCount") ?: 0,
        )

        override fun encode(value: RestModeAnnotation, c: KeyedEncodingContainer) {
            c.encode(value.active, "active")
            c.encodeDateIfPresent(value.since, "since")
            c.encode(value.episodeCount, "episodeCount")
        }
    }
}

/** What pulls the score up and what pulls it down on the same day. */
@Serializable
data class HealthScoreTension(val band: String? = null, val positive: List<String>, val negative: List<String>) {
    val isShown: Boolean
        get() = positive.isNotEmpty() && negative.isNotEmpty()
}

// inlined: severity: the order of the cases
