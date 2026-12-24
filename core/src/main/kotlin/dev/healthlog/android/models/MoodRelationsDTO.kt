package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/mood/insights`: what goes along with a mood, how steady it is, and the patterns the server found. */
@Serializable(with = MoodRelationsResponse.Serializer::class)
data class MoodRelationsResponse(
    val tagInfluence: TagInfluence = TagInfluence.empty,
    val betterDays: List<BetterDayFactor> = emptyList(),
    val factorCrosstab: List<FactorMetricCrosstabRow> = emptyList(),
    val stability: MoodStability? = null,
    /** The days [stability] covers. Null from a server that does not say. */
    val stabilityWindowDays: Int? = null,
    /** Null from a server without patterns, empty when it found none. */
    val patterns: List<MoodPattern>? = null,
) {
    /** Then the page leaves the whole region out. */
    val isEmpty: Boolean
        get() = tagInfluence.isEmpty && betterDays.isEmpty() && factorCrosstab.isEmpty()

    internal object Serializer : HandWrittenCodable<MoodRelationsResponse>("MoodRelationsResponse") {
        override fun init(c: KeyedDecodingContainer) = MoodRelationsResponse(
            tagInfluence = c.decodeIfPresent<TagInfluence>("tagInfluence") ?: TagInfluence.empty,
            betterDays = c.decodeIfPresent<List<BetterDayFactor>>("betterDays").orEmpty(),
            factorCrosstab = c.decodeIfPresent<List<FactorMetricCrosstabRow>>("factorCrosstab").orEmpty(),
            stability = tryOrNull { c.decodeIfPresent<MoodStability>("stability") },
            stabilityWindowDays = tryOrNull { c.decodeIfPresent<Int>("stabilityWindowDays") },
            patterns = MoodPattern.decodeList(from = c, forKey = "patterns"),
        )

        override fun encode(value: MoodRelationsResponse, c: KeyedEncodingContainer) {
            c.encode(value.tagInfluence, "tagInfluence")
            c.encode(value.betterDays, "betterDays")
            c.encode(value.factorCrosstab, "factorCrosstab")
            c.encodeIfPresent(value.stability, "stability")
            c.encodeIfPresent(value.stabilityWindowDays, "stabilityWindowDays")
            c.encodeIfPresent(value.patterns, "patterns")
        }
    }
}

/** A metric on the days a factor was rated low beside the days it was rated high. */
@Serializable
data class FactorMetricCrosstabRow(
    val factor: String,
    val labelKey: String,
    val categoryKey: String,
    val icon: String? = null,
    val inverse: Boolean,
    /** `sleepDuration`, `steps` and so on. */
    val metricKey: String,
    /** The unit in words: `hours`, `steps`. */
    val display: String,
    val mode: String,
    val lowDays: Int,
    val highDays: Int,
    val lowAvg: Double,
    val highAvg: Double,
    /** `lowAvg` minus `highAvg`. */
    val delta: Double,
    val pValue: Double,
    val qValue: Double,
    val confidence: MoodConfidence,
    /** The person called it not relevant. */
    val dismissed: Boolean? = null,
) {
    val id: String
        get() = "$factor:$metricKey"

    /** The smaller side is the honest number of days. */
    val minGroupDays: Int
        get() = minOf(lowDays, highDays)
}

/** The tags of a person's own words, and the ones of the catalogue. */
@Serializable(with = TagInfluence.Serializer::class)
data class TagInfluence(val flat: List<TagInfluenceRow> = emptyList(), val structured: List<TagInfluenceRow> = emptyList()) {
    val isEmpty: Boolean
        get() = flat.isEmpty() && structured.isEmpty()

    internal object Serializer : HandWrittenCodable<TagInfluence>("TagInfluence") {
        override fun init(c: KeyedDecodingContainer) = TagInfluence(
            flat = c.decodeIfPresent<List<TagInfluenceRow>>("flat").orEmpty(),
            structured = c.decodeIfPresent<List<TagInfluenceRow>>("structured").orEmpty(),
        )

        override fun encode(value: TagInfluence, c: KeyedEncodingContainer) {
            c.encode(value.flat, "flat")
            c.encode(value.structured, "structured")
        }
    }

    companion object {
        val empty = TagInfluence()
    }
}

/** How sure the server is. A word it adds later counts as the least sure one. */
@Serializable(with = MoodConfidence.Serializer::class)
enum class MoodConfidence(override val rawValue: String) : RawRepresentable {
    low("low"),
    medium("medium"),
    high("high"),
    ;

    object Serializer : TolerantServerEnum<MoodConfidence>(entries, unknownFallback = low, wireVocabulary = "mood confidence")
}

/** The mood on days with a tag beside the days without it. */
@Serializable
data class TagInfluenceRow(
    val tag: String,
    /** Null for a tag in a person's own words. */
    val labelKey: String? = null,
    /** The name of a tag a person made. */
    val label: String? = null,
    val categoryKey: String? = null,
    val icon: String? = null,
    val withDays: Int,
    val withoutDays: Int,
    val withAvg: Double,
    val withoutAvg: Double,
    /** `withAvg` minus `withoutAvg`. */
    val delta: Double,
    val pValue: Double,
    val confidence: MoodConfidence,
) {
    val id: String
        get() = tag
    val isPositive: Boolean
        get() = delta >= 0
    val minGroupDays: Int
        get() = minOf(withDays, withoutDays)
}

/** One entry of the board of better days: a tag or a metric. */
@Serializable
data class BetterDayFactor(
    val source: Source,
    val key: String,
    val labelKey: String? = null,
    val label: String? = null,
    val categoryKey: String? = null,
    val icon: String? = null,
    val direction: Direction,
    /** The days behind it. */
    val n: Int,
    val confidence: MoodConfidence,
    /** For a tag. */
    val delta: Double? = null,
    /** For a metric. */
    val r: Double? = null,
) {
    @Serializable(with = Source.Serializer::class)
    enum class Source(override val rawValue: String) : RawRepresentable {
        tag("tag"),
        metric("metric"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Source>(entries, unknownFallback = unknown, wireVocabulary = "better-day factor source")
    }

    /** Up goes with a higher mood. */
    @Serializable(with = Direction.Serializer::class)
    enum class Direction(override val rawValue: String) : RawRepresentable {
        up("up"),
        down("down"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Direction>(entries, unknownFallback = unknown, wireVocabulary = "better-day factor direction")
    }

    val id: String
        get() = "${source.rawValue}:$key"
    val isPositive: Boolean
        get() = direction == Direction.up
}

/** A tag a person made is named by the server; its key would be a made-up word. */
object MoodCustomTagLabel {
    fun resolve(label: String?): String? = label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
}
