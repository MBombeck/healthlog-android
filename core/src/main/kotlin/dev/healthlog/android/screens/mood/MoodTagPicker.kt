package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** From a place on the slider to a score and back. The good end is always on the right, also for stress. */
class MoodRatedFactorScale(val scaleMin: Int, scaleMax: Int, val inverse: Boolean) {
    /** Never below the other end. */
    val scaleMax: Int = maxOf(scaleMax, scaleMin)
    private val span = this.scaleMax - scaleMin

    constructor(factor: MoodTagDTO) : this(scaleMin = factor.scaleMin, scaleMax = factor.scaleMax, inverse = factor.inverse)

    /** Two states only know their two ends. */
    fun rating(forPosition: Double, twoState: Boolean): Int {
        if (span == 0) return scaleMin
        val p = forPosition.coerceIn(0.0, 1.0)
        val goodness = if (twoState) (if (p >= 0.5) 1.0 else 0.0) else p
        val raw = if (inverse) scaleMax - goodness * span else scaleMin + goodness * span
        return raw.rounded().toInt().coerceIn(scaleMin, scaleMax)
    }

    fun position(forRating: Int): Double {
        if (span <= 0) return 0.5
        val clamped = forRating.coerceIn(scaleMin, scaleMax)
        val goodness = if (inverse) (scaleMax - clamped).toDouble() / span else (clamped - scaleMin).toDouble() / span
        return goodness.coerceIn(0.0, 1.0)
    }
}

/** Tags in a person's own words, within what the server takes. */
object MoodFreeTextTagRules {
    const val maximumCount = 20
    const val maximumLength = 50

    enum class InsertResult { inserted, empty, duplicate, tooLong, tooMany }

    /** Swift changes the list it is given; here the new one comes back with the result. */
    fun insert(raw: String, into: List<String>): Pair<InsertResult, List<String>> {
        val candidate = raw.trimmingWhitespacesAndNewlines()
        return when {
            candidate.isEmpty() -> InsertResult.empty to into
            candidate.characterCount > maximumLength -> InsertResult.tooLong to into
            into.any { it.equals(candidate, ignoreCase = true) } -> InsertResult.duplicate to into
            into.size >= maximumCount -> InsertResult.tooMany to into
            else -> InsertResult.inserted to into + candidate
        }
    }
}
