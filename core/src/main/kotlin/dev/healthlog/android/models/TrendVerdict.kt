package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Which way a change counts for this person, and against what that was judged. */
@Serializable(with = TrendVerdict.Serializer::class)
data class TrendVerdict(
    val direction: TrendDirectionSentiment,
    val targetPosition: WeightTrendJudgement.TargetPosition? = null,
    val basis: Basis = Basis.metricDefault,
) {
    @Serializable(with = Basis.Serializer::class)
    enum class Basis(override val rawValue: String) : RawRepresentable {
        personalTarget("personal_target"),
        profileDefault("profile_default"),
        metricDefault("metric_default"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Basis>(entries, unknownFallback = unknown, wireVocabulary = "trend verdict basis")
    }

    internal object Serializer : HandWrittenCodable<TrendVerdict>("TrendVerdict") {
        override fun init(c: KeyedDecodingContainer) = TrendVerdict(
            direction = tryOrNull { c.decode<TrendDirectionSentiment>("direction") } ?: TrendDirectionSentiment.unknown,
            targetPosition = tryOrNull { c.decodeIfPresent<WeightTrendJudgement.TargetPosition>("targetPosition") },
            basis = tryOrNull { c.decode<Basis>("basis") } ?: Basis.unknown,
        )

        override fun encode(value: TrendVerdict, c: KeyedEncodingContainer) {
            c.encode(value.direction, "direction")
            c.encodeIfPresent(value.targetPosition, "targetPosition")
            c.encode(value.basis, "basis")
        }
    }
}

/** The verdict on one change. Colour it by this and by nothing else. */
@Serializable(with = TrendSentiment.Serializer::class)
enum class TrendSentiment(override val rawValue: String) : RawRepresentable {
    positive("positive"),
    negative("negative"),
    neutral("neutral"),

    /** Drawn like [neutral]. */
    unknown("unknown"),
    ;

    /** The colour in words, null when there is nothing to add. */
    val spokenClause: String?
        get() = when (this) {
            positive -> localized("trend.verdict.spoken.positive")
            negative -> localized("trend.verdict.spoken.negative")
            neutral, unknown -> null
        }

    object Serializer : TolerantServerEnum<TrendSentiment>(entries, unknownFallback = unknown, wireVocabulary = "trend sentiment")
}

/** The first and the last day of a series. */
@Serializable
data class SeriesChange(val from: Double, val to: Double, val delta: Double, val sentiment: TrendSentiment)

/** A line the server asks the chart to draw, in the unit of the series. */
@Serializable
data class SeriesReferenceLine(
    val value: Double,
    val kind: Kind,
    val source: Source,
    val appliesTo: AppliesTo,
    val labelKey: String,
    /** In the account's language, which need not be the app's. Show [shownLabel]. */
    val label: String,
) {
    @Serializable(with = Kind.Serializer::class)
    enum class Kind(override val rawValue: String) : RawRepresentable {
        lower("lower"),
        upper("upper"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Kind>(entries, unknownFallback = unknown, wireVocabulary = "reference line kind")
    }

    @Serializable(with = Source.Serializer::class)
    enum class Source(override val rawValue: String) : RawRepresentable {
        personal("personal"),
        clinical("clinical"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Source>(entries, unknownFallback = unknown, wireVocabulary = "reference line source")
    }

    @Serializable(with = AppliesTo.Serializer::class)
    enum class AppliesTo(override val rawValue: String) : RawRepresentable {
        `value`("value"),

        /** The diastolic half of a blood pressure. */
        secondary("secondary"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<AppliesTo>(entries, unknownFallback = unknown, wireVocabulary = "reference line target")
    }

    val id: String
        get() = "${appliesTo.rawValue}.${kind.rawValue}.$labelKey.${value.swiftDescription()}"

    val shownLabel: String
        get() = when (labelKey) {
            "series.reference.targetUpper", "series.reference.targetLower",
            "series.reference.clinicalUpper", "series.reference.clinicalLower",
            -> localized(labelKey)
            else -> label
        }

    fun withValue(newValue: Double): SeriesReferenceLine = copy(value = newValue)

    companion object {
        /** Row by row: one that cannot be read goes alone. Null without the field, empty when there is nothing to draw. */
        internal fun decodeList(from: KeyedDecodingContainer, forKey: String): List<SeriesReferenceLine>? {
            if (!from.contains(forKey) || from.decodeNil(forKey)) return null
            return tryOrNull { from.decodeLossyArray<SeriesReferenceLine>(forKey) }?.filter { it.value.isFinite() }
        }
    }
}
// omitted: Lossy: decodeLossyArray does it

/** A band from a cited norm, in the unit of the record. */
@Serializable
data class RecordBenchmark(val low: Double, val high: Double, val unit: String, val source: String, val sourceLabel: String) {
    val isDrawable: Boolean
        get() = low.isFinite() && high.isFinite() && low <= high
}
