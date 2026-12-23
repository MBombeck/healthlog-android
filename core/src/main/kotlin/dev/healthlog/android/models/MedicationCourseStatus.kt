package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/**
 * Where today sits in a medication's course. The server resolves it on the
 * account's clock; it is never derived from `startsOn` and `endsOn` here.
 */
@Serializable(with = MedicationCourseStatus.Serializer::class)
enum class MedicationCourseStatus(override val rawValue: String) : RawRepresentable {
    upcoming("UPCOMING"),
    current("CURRENT"),
    ended("ENDED"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<MedicationCourseStatus>(entries, unknownFallback = unknown, wireVocabulary = "medication.courseStatus")
}
