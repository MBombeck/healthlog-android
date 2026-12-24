package dev.healthlog.android.models.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The answers of one section as they are edited. */
data class LifeSectionDraft(
    val key: LifeSectionKey,
    val smokingStatus: AnamnesisFactValue? = null,
    val tobacco: LifeTobaccoDetail = LifeTobaccoDetail.empty,
    val activity: LifeActivityHabit = LifeActivityHabit.empty,
    val shiftSchedule: AnamnesisFactValue? = null,
    val work: LifeWorkContext = LifeWorkContext.empty,
    val freeWeekdays: LifeFreeWeekdays = LifeFreeWeekdays.empty,
    val habits: LifeHabits = LifeHabits.empty,
    val goals: LifeHealthGoals = LifeHealthGoals.empty,
) {
    /** Everyone but who never smoked is asked. */
    val asksTobaccoDetails: Boolean get() = smokingStatus != AnamnesisFactValue.never
    val asksCigarettesPerDay: Boolean get() = asksTobaccoDetails && LifeTobaccoProduct.cigarettes in tobacco.products
    val asksQuitMonth: Boolean get() = smokingStatus == AnamnesisFactValue.former
    val asksNightWork: Boolean get() = shiftSchedule == AnamnesisFactValue.fixedShift || shiftSchedule == AnamnesisFactValue.rotating

    /** As it is saved: an answer to a question that is no longer asked goes. */
    val normalized: LifeSectionDraft
        get() {
            var detail = tobacco
            if (!asksTobaccoDetails) detail = detail.copy(products = emptyList(), startYear = null)
            if (!copy(tobacco = detail).asksCigarettesPerDay) detail = detail.copy(cigarettesPerDay = null)
            if (!asksQuitMonth) detail = detail.copy(quitMonth = null)
            return copy(tobacco = detail, work = if (asksNightWork) work else work.copy(nightWork = null))
        }

    /** What has to be written so that [against] says this, in the order of the kinds. */
    fun writes(against: LifeSection, validFrom: String?): List<LifeFactWrite> {
        val draft = normalized
        return key.kinds.mapNotNull { draft.write(it, current = against.fact(it), validFrom = validFrom) }
    }

    fun hasChanges(against: LifeSection): Boolean = writes(against, validFrom = null).isNotEmpty()

    private fun write(kind: LifeFactKind, current: LifeFact?, validFrom: String?): LifeFactWrite? {
        if (current?.value == LifeFactValue.Unsupported) return null
        val next = wireValue(kind)
        if (current == null) return next?.let { LifeFactWrite.Create(kind, it, validFrom) }
        // An empty form does not delete an answer nobody could read.
        if (next == null) return if (current.value == LifeFactValue.Unreadable) null else LifeFactWrite.Remove(current.id)
        if (current.isReadable && LifeFactWireValue.of(current.value) == next) return null
        return LifeFactWrite.Correct(current.id, kind, next, validFrom)
    }

    /** Null for "no answer". */
    internal fun wireValue(kind: LifeFactKind): LifeFactWireValue? = when (kind) {
        LifeFactKind.smokingStatus -> smokingStatus?.let { LifeFactWireValue.Text(it.rawValue) }
        LifeFactKind.shiftSchedule -> shiftSchedule?.let { LifeFactWireValue.Text(it.rawValue) }
        LifeFactKind.tobaccoDetail -> LifeFactWireValue.Tobacco(tobacco).takeUnless { tobacco.isEmpty }
        LifeFactKind.activityHabit -> LifeFactWireValue.Activity(activity).takeUnless { activity.isEmpty }
        LifeFactKind.workContext -> LifeFactWireValue.Work(work).takeUnless { work.isEmpty }
        LifeFactKind.freeWeekdays -> LifeFactWireValue.FreeWeekdays(LifeFreeWeekdays(freeWeekdays.days.sorted())).takeUnless { freeWeekdays.isEmpty }
        LifeFactKind.habits -> LifeFactWireValue.Habits(habits).takeUnless { habits.isEmpty }
        LifeFactKind.healthGoals -> LifeFactWireValue.Goals(goals).takeUnless { goals.isEmpty }
    }

    companion object {
        operator fun invoke(section: LifeSection): LifeSectionDraft = section.facts.fold(LifeSectionDraft(key = section.key)) { draft, fact ->
            when (val value = fact.value) {
                is LifeFactValue.SmokingStatus -> draft.copy(smokingStatus = value.value)
                is LifeFactValue.ShiftSchedule -> draft.copy(shiftSchedule = value.value)
                is LifeFactValue.Tobacco -> draft.copy(tobacco = value.value)
                is LifeFactValue.Activity -> draft.copy(activity = value.value)
                is LifeFactValue.Work -> draft.copy(work = value.value)
                is LifeFactValue.FreeWeekdays -> draft.copy(freeWeekdays = value.value)
                is LifeFactValue.Habits -> draft.copy(habits = value.value)
                is LifeFactValue.Goals -> draft.copy(goals = value.value)
                LifeFactValue.Unreadable, LifeFactValue.Unsupported -> draft
            }
        }
    }
}

/** One request of a save. */
sealed interface LifeFactWrite {
    data class Create(val kind: LifeFactKind, val value: LifeFactWireValue, val validFrom: String?) : LifeFactWrite
    data class Correct(val revisionID: String, val kind: LifeFactKind, val value: LifeFactWireValue, val validFrom: String?) : LifeFactWrite
    data class Remove(val revisionID: String) : LifeFactWrite
}

/** The `value` of a write: a word for the two closed kinds, an object for the others. */
@Serializable(with = LifeFactWireValue.Serializer::class)
sealed interface LifeFactWireValue {
    data class Text(val value: String) : LifeFactWireValue
    data class Tobacco(val value: LifeTobaccoDetail) : LifeFactWireValue
    data class Activity(val value: LifeActivityHabit) : LifeFactWireValue
    data class Work(val value: LifeWorkContext) : LifeFactWireValue
    data class FreeWeekdays(val value: LifeFreeWeekdays) : LifeFactWireValue
    data class Habits(val value: LifeHabits) : LifeFactWireValue
    data class Goals(val value: LifeHealthGoals) : LifeFactWireValue

    companion object {
        /** An answer as it would be written, to hold it against the draft. */
        internal fun of(value: LifeFactValue): LifeFactWireValue? = when (value) {
            is LifeFactValue.SmokingStatus -> Text(value.value.rawValue)
            is LifeFactValue.ShiftSchedule -> Text(value.value.rawValue)
            is LifeFactValue.Tobacco -> Tobacco(value.value)
            is LifeFactValue.Activity -> Activity(value.value)
            is LifeFactValue.Work -> Work(value.value)
            is LifeFactValue.FreeWeekdays -> FreeWeekdays(LifeFreeWeekdays(value.value.days.sorted()))
            is LifeFactValue.Habits -> Habits(value.value)
            is LifeFactValue.Goals -> Goals(value.value)
            LifeFactValue.Unreadable, LifeFactValue.Unsupported -> null
        }
    }

    internal object Serializer : KSerializer<LifeFactWireValue> {
        override val descriptor = buildClassSerialDescriptor("LifeFactWireValue")
        override fun deserialize(decoder: Decoder): LifeFactWireValue = error("only sent")

        override fun serialize(encoder: Encoder, value: LifeFactWireValue) = when (value) {
            is Text -> encoder.encodeString(value.value)
            is Tobacco -> encoder.encodeSerializableValue(LifeTobaccoDetail.serializer(), value.value)
            is Activity -> encoder.encodeSerializableValue(LifeActivityHabit.serializer(), value.value)
            is Work -> encoder.encodeSerializableValue(LifeWorkContext.serializer(), value.value)
            is FreeWeekdays -> encoder.encodeSerializableValue(LifeFreeWeekdays.serializer(), value.value)
            is Habits -> encoder.encodeSerializableValue(LifeHabits.serializer(), value.value)
            is Goals -> encoder.encodeSerializableValue(LifeHealthGoals.serializer(), value.value)
        }
    }
}
// inlined: create, correct, remove, string: `Create`, `Correct`, `Remove` and `Text`, cases of an interface
