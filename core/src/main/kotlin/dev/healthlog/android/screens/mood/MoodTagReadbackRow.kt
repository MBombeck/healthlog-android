package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.util.localized

/** The score of a factor in one word. A lot of stress reads "bad". */
enum class MoodRatedQuality {
    bad,
    mid,
    good,
    ;

    val localizedWord: String
        get() = when (this) {
            bad -> localized("mood.ratedFactor.quality.bad")
            mid -> localized("mood.ratedFactor.quality.mid")
            good -> localized("mood.ratedFactor.quality.good")
        }

    companion object {
        fun resolve(rating: Int, factor: MoodTagDTO): MoodRatedQuality {
            val goodness = MoodRatedFactorScale(factor = factor).position(forRating = rating)
            return if (goodness < 0.34) bad else if (goodness < 0.67) mid else good
        }
    }
}
