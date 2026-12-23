package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.EndMedicationCourseResult
import dev.healthlog.android.models.MedicationCourseList
import dev.healthlog.android.models.StartMedicationCourseBody
import dev.healthlog.android.models.UpdateMedicationCourseBody
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.HLError

/** The server's word for "no course is running". */
val MedicationsRepository.Companion.courseNotRunningCode: String
    get() = "medications.course.notRunning"

suspend fun MedicationsRepository.endCourse(medicationID: String): EndMedicationCourseResult =
    api.send(APIRequest.post<EndMedicationCourseResult, _>("/api/medications/$medicationID/courses/end", EmptyPayload()))

/** [startsOn] is `YYYY-MM-DD`. The answer is the course, so the list has to be read again. */
suspend fun MedicationsRepository.startCourse(medicationID: String, startsOn: String) {
    api.send(APIRequest.post<EmptyResponse, _>("/api/medications/$medicationID/courses", StartMedicationCourseBody(startsOn)))
}

suspend fun MedicationsRepository.courses(medicationID: String): MedicationCourseList =
    api.send(APIRequest.get<MedicationCourseList>("/api/medications/$medicationID/courses"))

suspend fun MedicationsRepository.updateCourse(medicationID: String, courseID: String, startsOn: String, endsOn: String) {
    api.send(
        APIRequest.patch<EmptyResponse, _>("/api/medications/$medicationID/courses/$courseID", UpdateMedicationCourseBody(startsOn, endsOn)),
    )
}

/** The doses of the course stay in the history. */
suspend fun MedicationsRepository.deleteCourse(medicationID: String, courseID: String) {
    api.send(APIRequest.delete<EmptyResponse>("/api/medications/$medicationID/courses/$courseID"))
}

fun MedicationsRepository.Companion.courseErrorCode(error: Throwable): String? = (error as? HLError.Server)?.code
