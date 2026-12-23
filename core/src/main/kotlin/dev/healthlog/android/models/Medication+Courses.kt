package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Whether the server knows courses. A one-time dose has its single one and nothing to list. */
val Medication.offersCourseHistory: Boolean
    get() = courseCount != null && !oneShot

@Serializable(with = MedicationCourse.Serializer::class)
data class MedicationCourse(
    val id: String,
    /** `YYYY-MM-DD`, like [endsOn]. */
    val startsOn: String,
    val endsOn: String?,
    val endedAt: Instant? = null,
    /** Null for a word this app does not know. */
    val status: Status?,
) {
    enum class Status(override val rawValue: String) : RawRepresentable {
        upcoming("UPCOMING"),
        current("CURRENT"),
        ended("ENDED"),
    }

    internal object Serializer : HandWrittenCodable<MedicationCourse>("MedicationCourse") {
        override fun init(c: KeyedDecodingContainer) = MedicationCourse(
            id = c.decode<String>("id"),
            startsOn = c.decode<String>("startsOn"),
            endsOn = tryOrNull { c.decodeIfPresent<String>("endsOn") },
            endedAt = tryOrNull { c.decodeDateIfPresent("endedAt") },
            status = Status.entries.fromRawValue(tryOrNull { c.decodeIfPresent<String>("status") }),
        )
    }

    /** A running or planned one is changed through the medication itself. */
    val isCorrectable: Boolean
        get() = status == Status.ended

    val startDay: Instant?
        get() = MedicationWireDTO.parseCourseDate(startsOn)

    val endDay: Instant?
        get() = MedicationWireDTO.parseCourseDate(endsOn)
}

/** A course that cannot be read is left out, the list stays. */
@Serializable(with = MedicationCourseList.Serializer::class)
data class MedicationCourseList(val courses: List<MedicationCourse>, val canStartCourse: Boolean) {
    internal object Serializer : HandWrittenCodable<MedicationCourseList>("MedicationCourseList") {
        override fun init(c: KeyedDecodingContainer) = MedicationCourseList(
            courses = tryOrNull { c.decodeLossyArray<MedicationCourse>("courses") } ?: emptyList(),
            canStartCourse = tryOrNull { c.decodeIfPresent<Boolean>("canStartCourse") } ?: false,
        )
    }

    val newestFirst: List<MedicationCourse>
        get() = courses.sortedByDescending { it.startsOn }
}

/** The corrected days of a past course. Both always go out. */
@Serializable
data class UpdateMedicationCourseBody(val startsOn: String, val endsOn: String)
// omitted: Lossy: decodeLossyArray does it
// omitted: course: the property of the Lossy wrapper
