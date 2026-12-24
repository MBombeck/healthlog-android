package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import java.time.Instant
import kotlinx.serialization.Serializable

// Ending and starting a course is the server's to allow. A server without the
// fields keeps the old way: end by the last day, no start.

val Medication.serverEndsCourseNow: Boolean
    get() = canEndCourse != null

val Medication.offersEndCourse: Boolean
    get() = active && (canEndCourse ?: true)

val Medication.offersCourseStart: Boolean
    get() = active && canStartCourse == true

/**
 * "Active" as every reader means it: the switch is on and the course has not ended. An upcoming course stays active, and so
 * does one of a server that says nothing about courses. [Medication.active] itself is the switch: pausing and editing use it.
 */
val Medication.countsAsActive: Boolean
    get() = active && courseStatus != MedicationCourseStatus.ended

/** Ended, whatever the switch says. Then there is nothing left to pause or to resume. */
val Medication.courseHasEnded: Boolean
    get() = courseStatus == MedicationCourseStatus.ended

/** From the moment of the end on nothing is due, whatever an old flag says. */
val Medication.hasEndedCourseNow: Boolean
    get() = endedAt != null

/** The medication right after an end, before the server's row is back. */
fun Medication.endingCourse(result: EndMedicationCourseResult, now: Instant): Medication = copy(
    endedAt = result.endedAt ?: now,
    endsOn = MedicationWireDTO.parseCourseDate(result.endsOn) ?: endsOn,
    courseStatus = MedicationCourseStatus.ended,
    intakeActionable = false,
    remindersActive = false,
    canEndCourse = false,
    canStartCourse = false,
)

@Serializable
data class EndMedicationCourseResult(
    val startsOn: String? = null,
    val endsOn: String? = null,
    val endedAt: WireDate? = null,
)

/** A course from [startsOn], a day of the person's calendar, without an end. */
@Serializable
data class StartMedicationCourseBody(val startsOn: String)
