package dev.healthlog.android.models

import androidx.compose.runtime.State
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * **The guided week of blood pressure at home**: `week` on
 * `GET /api/measurements/blood-pressure/home-week`, behind
 * [ServerFeatureKey.bloodPressureWeek].
 *
 * Every figure is the server's. It decides which reading counts, forms the means
 * and names the value they stand beside; the app draws what it gets and computes
 * no mean, no share and no comparison.
 *
 * The contract is a draft, and this file is the one place that knows its names.
 * A state this app does not know reads as "still to come", a reason it does not
 * know as "does not count", so the server may add either.
 */
@Serializable(with = BloodPressureWeek.Serializer::class)
data class BloodPressureWeek(
    val id: String,
    val status: Status,
    val plannedDays: Int,
    /** 1 to 7 while the week runs, null before its first day and after. */
    val dayIndexToday: Int?,
    /** The zone the week was started in; its times are read there. */
    val timeZone: String,
    val days: List<Day>,
    val progress: Progress,
    val summary: Summary,
    /** Null also for a step of a newer server this app does not know. */
    val nextStep: NextStep?,
) {
    @Serializable(with = Status.Serializer::class)
    enum class Status(override val rawValue: String) : RawRepresentable {
        active("active"),
        completed("completed"),
        cancelled("cancelled"),
        ;

        /** An unknown state shows nothing, like a week that was ended. */
        object Serializer : TolerantServerEnum<Status>(entries, unknownFallback = cancelled, wireVocabulary = "blood pressure week status")
    }

    /** The half of a day a pair of readings belongs to. */
    @Serializable
    enum class Part(override val rawValue: String) : RawRepresentable {
        @SerialName("morning")
        morning("morning"),

        @SerialName("evening")
        evening("evening"),
    }

    @Serializable
    data class Slot(val state: State, val readings: List<Reading> = emptyList()) {
        @Serializable(with = State.Serializer::class)
        enum class State(override val rawValue: String) : RawRepresentable {
            upcoming("upcoming"),
            `open`("open"),
            one("one"),
            complete("complete"),
            missed("missed"),
            ;

            object Serializer : TolerantServerEnum<State>(entries, unknownFallback = upcoming, wireVocabulary = "blood pressure week slot")
        }
    }

    @Serializable
    data class Reading(
        @SerialName("measurementId") val id: String,
        val at: WireDate,
        val systolic: Int,
        val diastolic: Int,
        val pulse: Int? = null,
        val counted: Boolean,
        val reason: Reason? = null,
    ) {
        /** Why a reading does not count. */
        @Serializable(with = Reason.Serializer::class)
        enum class Reason(override val rawValue: String) : RawRepresentable {
            dayOne("day_one"),
            extra("extra"),
            tooClose("too_close"),
            outsidePair("outside_pair"),
            cuffless("cuffless"),
            duplicate("duplicate"),

            /** A reason of a newer server. */
            other("other"),
            ;

            object Serializer : TolerantServerEnum<Reason>(entries, unknownFallback = other, wireVocabulary = "blood pressure week reason")
        }
    }

    @Serializable
    data class Day(
        /** `YYYY-MM-DD`, where the person is. */
        val day: String,
        val dayIndex: Int,
        val morning: Slot,
        val evening: Slot,
    ) {
        val id: Int
            get() = dayIndex

        fun slot(part: Part): Slot = if (part == Part.morning) morning else evening
    }

    @Serializable
    data class Progress(val countedReadings: Int, val plannedReadings: Int)

    /** A mean in whole mmHg; null while too few readings count. */
    @Serializable
    data class Mean(
        val systolic: Int? = null,
        val diastolic: Int? = null,
        /** The counted readings behind it. */
        val count: Int? = null,
    )

    @Serializable
    data class Reference(
        val systolic: Int,
        val diastolic: Int,
        /** The server's checked source for the value. Without one the app knows, the value is not shown. */
        val citationId: String? = null,
    )

    @Serializable
    data class Summary(
        val overall: Mean,
        val morning: Mean,
        val evening: Mean,
        val pulse: Int? = null,
        val minReadings: Int,
        /** As many are needed in the mornings and again in the evenings. */
        val minPartReadings: Int? = null,
        val reference: Reference? = null,
    )

    /** The second reading of a pair is due. */
    @Serializable
    data class NextStep(
        val kind: String,
        val slot: Part,
        val after: WireDate,
        /** Until when a second reading still makes the pair. */
        val until: WireDate? = null,
    ) {
        constructor(slot: Part, after: Instant, until: Instant?) : this(kind = secondReading, slot = slot, after = after, until = until)

        companion object {
            const val secondReading = "second_reading"
        }
    }

    /** Running or finished; an ended week shows nowhere. */
    val isShown: Boolean
        get() = status != Status.cancelled

    /** The day the running week stands on, null before it begins. An answer without [dayIndexToday] stands on the last day that has begun. */
    val currentDay: Int?
        get() = if (status != Status.active) {
            null
        } else {
            dayIndexToday ?: days.lastOrNull { it.morning.state != Slot.State.upcoming || it.evening.state != Slot.State.upcoming }?.dayIndex
        }

    /** The step while it still helps: one whose time has passed is not asked for, even before the next read says so. */
    fun dueStep(at: Instant): NextStep? {
        if (status != Status.active || nextStep == null) return null
        return nextStep.takeUnless { it.until != null && it.until <= at }
    }

    /** Whether any reading fell into the week, counted or not. */
    val hasReadings: Boolean
        get() = days.any { it.morning.readings.isNotEmpty() || it.evening.readings.isNotEmpty() }

    internal object Serializer : HandWrittenCodable<BloodPressureWeek>("BloodPressureWeek") {
        override fun init(c: KeyedDecodingContainer) = BloodPressureWeek(
            id = c.decode<String>("id"),
            status = c.decode<Status>("status"),
            plannedDays = c.decode<Int>("plannedDays"),
            dayIndexToday = c.decodeIfPresent<Int>("dayIndexToday"),
            timeZone = c.decodeIfPresent<String>("timeZone") ?: "",
            days = c.decode<List<Day>>("days"),
            progress = c.decode<Progress>("progress"),
            summary = c.decode<Summary>("summary"),
            nextStep = c.tryDecode<NextStep>("nextStep")?.takeIf { it.kind == NextStep.secondReading },
        )
    }
}

/** `data` of the three routes of the week. */
@Serializable
data class BloodPressureWeekEnvelope(val week: BloodPressureWeek? = null)

/** The body of the start. */
@Serializable
data class BloodPressureWeekStart(
    val startDay: FirstDay = FirstDay.today,
    val morningHour: Int = 7,
    val eveningHour: Int = 19,
    val reminders: Boolean = true,
) {
    @Serializable
    enum class FirstDay(override val rawValue: String) : RawRepresentable {
        @SerialName("today")
        today("today"),

        @SerialName("tomorrow")
        tomorrow("tomorrow"),
    }

    companion object {
        /** The hours the server takes for the two reminders. */
        val morningHours: List<Int> = (4..11).toList()
        val eveningHours: List<Int> = (18..23).toList()
    }
}
