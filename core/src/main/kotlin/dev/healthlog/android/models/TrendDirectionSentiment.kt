package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** Which way a change counts as progress. The server's verdict, never derived here. */
@Serializable(with = TrendDirectionSentiment.Serializer::class)
enum class TrendDirectionSentiment(override val rawValue: String) : RawRepresentable {
    upGood("up-good"),
    upBad("up-bad"),
    neutral("neutral"),

    /** Inside the target: staying level is good, a move either way is neutral. */
    hold("hold"),
    unknown("unknown"),
    ;

    enum class ChangeTone { favorable, adverse, neutral }

    enum class Change { rising, falling, level }

    fun tone(`for`: Change): ChangeTone = when (this) {
        upGood -> when (`for`) {
            Change.rising -> ChangeTone.favorable
            Change.falling -> ChangeTone.adverse
            Change.level -> ChangeTone.neutral
        }
        upBad -> when (`for`) {
            Change.falling -> ChangeTone.favorable
            Change.rising -> ChangeTone.adverse
            Change.level -> ChangeTone.neutral
        }
        hold -> if (`for` == Change.level) ChangeTone.favorable else ChangeTone.neutral
        neutral, unknown -> ChangeTone.neutral
    }

    object Serializer : TolerantServerEnum<TrendDirectionSentiment>(entries, unknownFallback = unknown, wireVocabulary = "trend direction sentiment")
}
