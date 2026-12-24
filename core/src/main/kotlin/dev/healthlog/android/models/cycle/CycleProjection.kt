package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** The start of one of the next cycles. */
@Serializable
data class CycleProjectedCycle(
    /** The how manieth from now. */
    val k: Int,
    val start: String,
    val periodLength: Int? = null,
    val bandStart: String,
    val bandEnd: String,
) {
    val id: Int
        get() = k
}

/** Why the server names the cycles it names. */
@Serializable(with = CycleProjectionState.Serializer::class)
enum class CycleProjectionState(override val rawValue: String) : RawRepresentable {
    ok("OK"),

    /** Fewer than three cycles: at most the next period. */
    learning("LEARNING"),

    /** The period is later than its band. Nothing is forecast from there. */
    late("LATE"),
    off("OFF"),
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<CycleProjectionState>(entries, unknownFallback = unknown, wireVocabulary = "cycle projection state")
}

/** What the card of the next cycles shows. */
sealed interface CycleUpcomingContent {
    data object None : CycleUpcomingContent
    data object Late : CycleUpcomingContent
    data class Cycles(val cycles: List<CycleProjectedCycle>) : CycleUpcomingContent

    companion object {
        /** @param showsNextPeriod the card above names the next period already */
        fun resolve(projection: List<CycleProjectedCycle>?, state: CycleProjectionState?, showsNextPeriod: Boolean): CycleUpcomingContent {
            if (projection == null || state == null) return None
            return when (state) {
                CycleProjectionState.late -> Late
                CycleProjectionState.off, CycleProjectionState.unknown -> None
                CycleProjectionState.ok, CycleProjectionState.learning -> {
                    val listed = projection.filter { !showsNextPeriod || it.k >= 2 }
                    if (listed.isEmpty()) None else Cycles(listed)
                }
            }
        }
    }
}
