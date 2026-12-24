package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.serialization.Serializable

/** How a person found the night, five steps as in the usual sleep diary. */
enum class SleepRatingLevel(val rawValue: Int) {
    veryPoor(1),
    poor(2),
    fair(3),
    good(4),
    veryGood(5),
    ;

    val id: Int
        get() = rawValue

    /** The name that is read aloud. The face carries no text. */
    val label: String
        get() = when (this) {
            veryGood -> localized("sleep.rating.level5")
            good -> localized("sleep.rating.level4")
            fair -> localized("sleep.rating.level3")
            poor -> localized("sleep.rating.level2")
            veryPoor -> localized("sleep.rating.level1")
        }

    companion object {
        /** The best on the left, as everywhere. */
        val shownOrder: List<SleepRatingLevel> = entries.reversed()

        /** Swift: `init?(rawValue:)`. */
        fun of(rawValue: Int?): SleepRatingLevel? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** What `PUT /api/sleep/rating` made of it. */
enum class SleepRatingSaveOutcome {
    /** 201: the first one of this night. */
    created,

    /** 200: it takes the place of an earlier one. */
    replaced,
}

enum class SleepRatingSaveFailure {
    /** The night is still ahead in the zone of the account. */
    futureNight,
    other,
    ;

    val message: String
        get() = when (this) {
            futureNight -> localized("sleep.rating.error.futureNight")
            other -> localized("sleep.rating.error.saveFailed")
        }

    companion object {
        const val futureNightCode = "sleep.rating.future_night"

        fun of(error: Throwable): SleepRatingSaveFailure = when {
            error is HLError.Server && error.status == 422 && error.code == futureNightCode -> futureNight
            error is HLError.RefusedWithReason && error.code == futureNightCode -> futureNight
            else -> other
        }
    }
}

/** [date] is the day of waking. */
@Serializable
data class SleepRatingBody(val date: String, val rating: Int)
