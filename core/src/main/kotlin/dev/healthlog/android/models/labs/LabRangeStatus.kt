package dev.healthlog.android.models.labs

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** The server's verdict against the reference range. Informative, never an alarm. A value on the limit is in range. */
@Serializable(with = LabRangeStatus.Serializer::class)
enum class LabRangeStatus(override val rawValue: String) : RawRepresentable {
    inRange("in-range"),
    below("below"),
    above("above"),

    /** Also for a word this app does not know. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<LabRangeStatus>(LabRangeStatus.entries, unknownFallback = unknown)
}
