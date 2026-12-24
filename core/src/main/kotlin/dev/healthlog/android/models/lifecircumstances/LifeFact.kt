package dev.healthlog.android.models.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.lenient
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The kinds of answers the life circumstances consist of. */
@Serializable
enum class LifeFactKind(override val rawValue: String) : RawRepresentable {
    @SerialName("SMOKING_STATUS")
    smokingStatus("SMOKING_STATUS"),

    @SerialName("SHIFT_SCHEDULE")
    shiftSchedule("SHIFT_SCHEDULE"),

    @SerialName("TOBACCO_DETAIL")
    tobaccoDetail("TOBACCO_DETAIL"),

    @SerialName("ACTIVITY_HABIT")
    activityHabit("ACTIVITY_HABIT"),

    @SerialName("WORK_CONTEXT")
    workContext("WORK_CONTEXT"),

    @SerialName("FREE_WEEKDAYS")
    freeWeekdays("FREE_WEEKDAYS"),

    @SerialName("HABITS")
    habits("HABITS"),

    @SerialName("HEALTH_GOALS")
    healthGoals("HEALTH_GOALS"),
}

/** One answer. */
sealed interface LifeFactValue {
    data class SmokingStatus(val value: AnamnesisFactValue) : LifeFactValue
    data class ShiftSchedule(val value: AnamnesisFactValue) : LifeFactValue
    data class Tobacco(val value: LifeTobaccoDetail) : LifeFactValue
    data class Activity(val value: LifeActivityHabit) : LifeFactValue
    data class Work(val value: LifeWorkContext) : LifeFactValue
    data class FreeWeekdays(val value: LifeFreeWeekdays) : LifeFactValue
    data class Habits(val value: LifeHabits) : LifeFactValue
    data class Goals(val value: LifeHealthGoals) : LifeFactValue

    /** The server cannot open it. */
    data object Unreadable : LifeFactValue

    /** This app cannot: it is never shown as an answer and never written over. */
    data object Unsupported : LifeFactValue
}

/** The answer that holds now. */
@Serializable(with = LifeFact.Serializer::class)
data class LifeFact(val id: String, val kind: LifeFactKind, val value: LifeFactValue, val validFrom: Instant, val createdAt: Instant? = null) {
    val isReadable: Boolean get() = value != LifeFactValue.Unreadable && value != LifeFactValue.Unsupported

    internal object Serializer : HandWrittenCodable<LifeFact>("LifeFact") {
        /** Fails only for a kind this app does not know, and then the row is left out. */
        override fun init(c: KeyedDecodingContainer): LifeFact {
            val kind = c.decode<LifeFactKind>("kind")
            return LifeFact(
                id = c.decode<String>("id"),
                kind = kind,
                value = if (c.lenient<Boolean>("unreadable") == true) LifeFactValue.Unreadable else value(kind, c) ?: LifeFactValue.Unsupported,
                validFrom = c.decodeDate("validFrom"),
                createdAt = tryOrNull { c.decodeDateIfPresent("createdAt") },
            )
        }

        private fun value(kind: LifeFactKind, c: KeyedDecodingContainer): LifeFactValue? {
            fun closed(of: AnamnesisFactKind): AnamnesisFactValue? = c.lenient<String>("value")?.let(::AnamnesisFactValue)?.takeIf(of::allows)
            return when (kind) {
                LifeFactKind.smokingStatus -> closed(AnamnesisFactKind.smokingStatus)?.let { LifeFactValue.SmokingStatus(it) }
                LifeFactKind.shiftSchedule -> closed(AnamnesisFactKind.shiftSchedule)?.let { LifeFactValue.ShiftSchedule(it) }
                LifeFactKind.tobaccoDetail -> c.lenient<LifeTobaccoDetail>("value")?.let { LifeFactValue.Tobacco(it) }
                LifeFactKind.activityHabit -> c.lenient<LifeActivityHabit>("value")?.let { LifeFactValue.Activity(it) }
                LifeFactKind.workContext -> c.lenient<LifeWorkContext>("value")?.let { LifeFactValue.Work(it) }
                LifeFactKind.freeWeekdays -> c.lenient<LifeFreeWeekdays>("value")?.let { LifeFactValue.FreeWeekdays(it) }
                LifeFactKind.habits -> c.lenient<LifeHabits>("value")?.let { LifeFactValue.Habits(it) }
                LifeFactKind.healthGoals -> c.lenient<LifeHealthGoals>("value")?.let { LifeFactValue.Goals(it) }
            }
        }
    }
}
// inlined: LifeSkippedElement: lenientList skips what it cannot read
// inlined: tobacco, activity, work, goals, unreadable, unsupported: classes of the same name with a capital
