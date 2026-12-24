package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** `GET /api/insights/correlations`: what goes along with what, after the correction for having looked at many pairs. */
@Serializable
data class CorrelationDiscoveryResponse(
    /** Also the ones marked as not relevant. The page hides them and offers them back. */
    val discovered: List<DiscoveredCorrelation>,
    val pairsTested: Int,
    val fdrQ: Double,
    val minPairs: Int,
)

/** One pair: a behaviour and what is seen the day after. It describes and never says why. */
@Serializable
data class DiscoveredCorrelation(
    val behaviour: String,
    val outcome: String,
    val n: Int,
    val r: Double,
    val pValue: Double,
    val qValue: Double,
    val interpretation: String,
    /** 1 for the day after, 0 for the surroundings of the same day. */
    val lagDays: Int,
    /** How the server words the strength: `high`, `moderate` or `faint`. */
    val tier: String? = null,
    val shrunkR: Double? = null,
    val nEff: Double? = null,
    /** The names in the language of the reader. */
    val behaviourLabel: String? = null,
    val outcomeLabel: String? = null,
    /** Needed to mark the pair. An older server gives none. */
    val patternId: String? = null,
    val canonicalKey: String? = null,
    val dismissed: Boolean? = null,
) {
    val id: String
        get() = canonicalKey ?: "$behaviour→$outcome@$lagDays"

    val isDismissed: Boolean
        get() = dismissed == true

    val isDismissable: Boolean
        get() = patternId != null

    enum class Direction { positive, negative }

    val direction: Direction
        get() = if (r >= 0) Direction.positive else Direction.negative

    enum class Strength { weak, moderate, strong }

    /** Null when the server says no word this app knows: then there is none, never a guess from [r]. */
    val strength: Strength?
        get() = when (tier) {
            "faint" -> Strength.weak
            "moderate" -> Strength.moderate
            "high" -> Strength.strong
            else -> null
        }
}
