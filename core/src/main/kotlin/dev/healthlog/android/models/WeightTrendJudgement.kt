package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** Which way a change of weight counts, judged by the server against the person's own target. */
@Serializable
data class WeightTrendJudgement(
    val direction: TrendDirectionSentiment,
    /** Null without a target or without a reading. */
    val targetPosition: TargetPosition? = null,
) {
    @Serializable(with = TargetPosition.Serializer::class)
    enum class TargetPosition(override val rawValue: String) : RawRepresentable {
        below("below"),
        inside("inside"),
        above("above"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<TargetPosition>(entries, unknownFallback = unknown, wireVocabulary = "weight target position")
    }

    companion object {
        /** What the server says an answer without the block means. */
        val legacyReading = WeightTrendJudgement(direction = TrendDirectionSentiment.upBad, targetPosition = null)
    }
}
