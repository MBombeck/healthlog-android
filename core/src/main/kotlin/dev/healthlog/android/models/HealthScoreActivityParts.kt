package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** The two halves of the activity part, steps and exercise. */
@Serializable(with = HealthScoreActivityParts.Serializer::class)
data class HealthScoreActivityParts(
    /** Which half gives the score. */
    val decidedBy: Decider,
    /** The exercise was held to the steps plus 50. */
    val capped: Boolean,
    /** Null with steps on fewer than 21 of the 28 days. */
    val steps: Steps?,
    val exercise: Exercise?,
) {
    enum class Decider(override val rawValue: String) : RawRepresentable { steps("steps"), exercise("exercise") }

    /** [plateau] is the count that gives the full score. */
    @Serializable
    data class Steps(val score: Int, val stepsPerDay: Int, val plateau: Int)

    @Serializable
    data class Exercise(
        val score: Int,
        val aerobicScore: Int,
        val strengthScore: Int,
        val moderateMinPerWeek: Int,
        val vigorousMinPerWeek: Int,
        val strengthDaysPerWeek: Double,
    )

    /** A half this app cannot name drops the block, instead of naming the wrong one. */
    internal object Serializer : HandWrittenCodable<HealthScoreActivityParts>("HealthScoreActivityParts") {
        override fun init(c: KeyedDecodingContainer) = HealthScoreActivityParts(
            decidedBy = c.decodeRaw<Decider>("decidedBy"),
            capped = c.tryDecode<Boolean>("capped") ?: false,
            steps = c.tryDecode<Steps>("steps"),
            exercise = c.tryDecode<Exercise>("exercise"),
        )
    }
}
