package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** One pattern the server found in the moods. The app words it and calculates nothing. */
@Serializable
data class MoodPattern(
    val id: String,
    val kind: Kind,
    val strength: Strength,
    val direction: Direction,
    val values: Values,
    val sampleSize: SampleSize,
) {
    @Serializable(with = Kind.Serializer::class)
    enum class Kind(override val rawValue: String) : RawRepresentable {
        previousDay("previous_day"),
        weekend("weekend"),
        bestWeekday("best_weekday"),
        notes("notes"),
        delayedTag("delayed_tag"),
        multipleEntries("multiple_entries"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Kind>(entries, unknownFallback = unknown, wireVocabulary = "mood pattern kind")
    }

    @Serializable(with = Strength.Serializer::class)
    enum class Strength(override val rawValue: String) : RawRepresentable {
        weak("weak"),
        moderate("moderate"),
        strong("strong"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Strength>(entries, unknownFallback = unknown, wireVocabulary = "mood pattern strength")
    }

    @Serializable(with = Direction.Serializer::class)
    enum class Direction(override val rawValue: String) : RawRepresentable {
        higher("higher"),
        lower("lower"),
        none("none"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Direction>(entries, unknownFallback = unknown, wireVocabulary = "mood pattern direction")
    }

    /** The two averages the pattern compares, 1 to 5. */
    @Serializable
    data class Values(
        val subject: Double,
        val comparison: Double,
        val delta: Double,
        /** Only `best_weekday`: 0 is Monday, 6 is Sunday. */
        val weekday: Int? = null,
        /** Only `delayed_tag`. */
        val tagKey: String? = null,
        /** Only `delayed_tag`, in the language of the account. */
        val tagLabel: String? = null,
    )

    /** The days on each side. */
    @Serializable
    data class SampleSize(val subject: Int, val comparison: Int)

    companion object {
        /** Row by row in the server's order. Null without the field: an older server says nothing about patterns. */
        internal fun decodeList(from: KeyedDecodingContainer, forKey: String): List<MoodPattern>? {
            if (!from.contains(forKey) || from.decodeNil(forKey)) return null
            return tryOrNull { from.decodeLossyArray<MoodPattern>(forKey) }
        }
    }
}
// omitted: Lossy: decodeLossyArray does it
