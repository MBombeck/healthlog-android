package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The target range of every metric that has one, and how the readings sit in it. */
@Serializable
data class InsightsTargetsResponseDTO(
    val targets: List<TargetItem>,
    val pageSummary: PageSummary,
    val bpDiastolic: BPDiastolic? = null,
    val profile: Profile? = null,
) {
    @Serializable(with = TargetItemSerializer::class)
    data class TargetItem(
        val type: String,
        val label: String,
        val current: Double?,
        val average30: Double?,
        val trend: Trend?,
        val unit: String,
        val range: Range?,
        val classification: Classification?,
        val source: String,
        val daysInRange7d: Int,
        val daysLogged7d: Int,
        val daysInRange30d: Int,
        val daysLogged30d: Int,
        val lastMetGoalAt: String?,
        val streakDays: Int,
        val insufficientData: Boolean,
        /** Null for a day without a reading. */
        val consistency7d: List<ConsistencyBucket?>,
        /** Which way a change counts, judged against the person's own range. Null from an older server. */
        val direction: TrendVerdict? = null,
        /** The verdict on this target's own [trend]. */
        val trendSentiment: TrendSentiment? = null,
    ) {
        val id: String
            get() = type

        @Serializable(with = Trend.Serializer::class)
        enum class Trend(override val rawValue: String) : RawRepresentable {
            up("up"),
            down("down"),
            stable("stable"),
            unknown("unknown"),
            ;

            object Serializer : TolerantServerEnum<Trend>(entries, unknownFallback = unknown, wireVocabulary = "target trend")
        }

        @Serializable(with = ConsistencyBucket.Serializer::class)
        enum class ConsistencyBucket(override val rawValue: String) : RawRepresentable {
            inBand("in"),
            nearBand("near"),
            outBand("out"),

            /** Drawn like a day without a verdict. */
            unknown("unknown"),
            ;

            object Serializer : TolerantServerEnum<ConsistencyBucket>(
                entries, unknownFallback = unknown, wireVocabulary = "target consistency bucket",
            )
        }

        @Serializable
        data class Range(val min: Double, val max: Double)

        @Serializable
        data class Classification(val category: String, val color: String)
    }

    @Serializable
    data class PageSummary(val targetsMetThisWeek: Int, val totalTargets: Int, val streakHighlight: StreakHighlight? = null) {
        @Serializable
        data class StreakHighlight(val metric: String, val days: Int)
    }

    /** The other half of the blood pressure target, which stands under the systolic type. */
    @Serializable
    data class BPDiastolic(val current: Double? = null, val average30: Double? = null, val range: TargetItem.Range? = null)

    @Serializable
    data class Profile(
        val heightCm: Double? = null,
        val age: Int? = null,
        val gender: String? = null,
        val glucoseUnit: String? = null,
    )

    /** The two verdicts decode on their own, the rest as strictly as before. */
    internal object TargetItemSerializer : HandWrittenCodable<TargetItem>("InsightsTargetsResponseDTO.TargetItem") {
        override fun init(c: KeyedDecodingContainer) = TargetItem(
            type = c.decode<String>("type"),
            label = c.decode<String>("label"),
            current = c.decodeIfPresent<Double>("current"),
            average30 = c.decodeIfPresent<Double>("average30"),
            trend = c.decodeIfPresent<TargetItem.Trend>("trend"),
            unit = c.decode<String>("unit"),
            range = c.decodeIfPresent<TargetItem.Range>("range"),
            classification = c.decodeIfPresent<TargetItem.Classification>("classification"),
            source = c.decode<String>("source"),
            daysInRange7d = c.decode<Int>("daysInRange7d"),
            daysLogged7d = c.decode<Int>("daysLogged7d"),
            daysInRange30d = c.decode<Int>("daysInRange30d"),
            daysLogged30d = c.decode<Int>("daysLogged30d"),
            lastMetGoalAt = c.decodeIfPresent<String>("lastMetGoalAt"),
            streakDays = c.decode<Int>("streakDays"),
            insufficientData = c.decode<Boolean>("insufficientData"),
            consistency7d = c.decode<List<TargetItem.ConsistencyBucket?>>("consistency7d"),
            direction = tryOrNull { c.decodeIfPresent<TrendVerdict>("direction") },
            trendSentiment = tryOrNull { c.decodeIfPresent<TrendSentiment>("trendSentiment") },
        )

        override fun encode(value: TargetItem, c: KeyedEncodingContainer) {
            c.encode(value.type, "type")
            c.encode(value.label, "label")
            c.encodeIfPresent(value.current, "current")
            c.encodeIfPresent(value.average30, "average30")
            c.encodeIfPresent(value.trend, "trend")
            c.encode(value.unit, "unit")
            c.encodeIfPresent(value.range, "range")
            c.encodeIfPresent(value.classification, "classification")
            c.encode(value.source, "source")
            c.encode(value.daysInRange7d, "daysInRange7d")
            c.encode(value.daysLogged7d, "daysLogged7d")
            c.encode(value.daysInRange30d, "daysInRange30d")
            c.encode(value.daysLogged30d, "daysLogged30d")
            c.encodeIfPresent(value.lastMetGoalAt, "lastMetGoalAt")
            c.encode(value.streakDays, "streakDays")
            c.encode(value.insufficientData, "insufficientData")
            c.encode(value.consistency7d, "consistency7d")
            c.encodeIfPresent(value.direction, "direction")
            c.encodeIfPresent(value.trendSentiment, "trendSentiment")
        }
    }
}
