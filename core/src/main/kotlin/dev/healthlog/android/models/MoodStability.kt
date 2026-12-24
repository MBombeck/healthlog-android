package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.rounded
import kotlinx.serialization.Serializable

/** How steady the moods are from day to day, as the server says it. */
@Serializable(with = MoodStability.Serializer::class)
data class MoodStability(
    val score: Int,
    val stdDev: Double,
    val band: Band,
    /** The days it was calculated from. */
    val days: Int,
) {
    /** Describes, never judges. */
    @Serializable(with = Band.Serializer::class)
    enum class Band(override val rawValue: String) : RawRepresentable {
        verySteady("verySteady"),
        steady("steady"),
        variable("variable"),
        veryVariable("veryVariable"),
        unknown("unknown"),
        ;

        val isFlagged: Boolean
            get() = this == veryVariable

        object Serializer : TolerantServerEnum<Band>(entries, unknownFallback = unknown, wireVocabulary = "mood stability band")
    }

    internal object Serializer : HandWrittenCodable<MoodStability>("MoodStability") {
        override fun init(c: KeyedDecodingContainer) = MoodStability(
            score = c.decode<Double>("score").rounded().toInt(),
            stdDev = c.decode<Double>("stdDev"),
            band = c.decode<Band>("band"),
            days = c.decodeIfPresent<Int>("days") ?: 0,
        )

        override fun encode(value: MoodStability, c: KeyedEncodingContainer) {
            c.encode(value.score, "score")
            c.encode(value.stdDev, "stdDev")
            c.encode(value.band, "band")
            c.encode(value.days, "days")
        }
    }
}
