package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** `GET /api/insights/ecg`: the recordings, newest first, without their curves. */
@Serializable
data class EcgListDTO(val recordings: List<EcgRecordingDTO>, val hasRecordings: Boolean) {
    val latest: EcgRecordingDTO?
        get() = recordings.firstOrNull()
}

@Serializable
data class EcgRecordingDTO(
    val id: String,
    val recordedAt: WireDate,
    val durationSeconds: Double? = null,
    val samplingFrequency: Double? = null,
    /** 0 for a verdict without a curve. */
    val sampleCount: Int,
    val averageHeartRate: Double? = null,
    val lead: String? = null,
    /** The verdict of the recording device, word for word. */
    val classification: String? = null,
    val source: String? = null,
    /** A recording without a curve is shown and leads nowhere. */
    val hasWaveform: Boolean,
) {
    val verdict: EcgClassification
        get() = EcgClassification.of(raw = classification)
}

/** The verdict of the device. The app repeats it and adds none. */
sealed interface EcgClassification {
    data object Irregular : EcgClassification
    data object NotDetected : EcgClassification
    data object Inconclusive : EcgClassification

    /** Levels of an event such as the steadiness of a walk, nothing about a rhythm. */
    data object Low : EcgClassification
    data object VeryLow : EcgClassification

    /** The device raised a notice. It says no more than that. */
    data object Fired : EcgClassification
    data object None : EcgClassification
    data class Unknown(val raw: String) : EcgClassification

    /** Brings the note to speak with a doctor. */
    val isNonNormalDeviceResult: Boolean
        get() = when (this) {
            Irregular, Inconclusive -> true
            NotDetected, Low, VeryLow, Fired, None, is Unknown -> false
        }

    companion object {
        fun of(raw: String?): EcgClassification = when (raw) {
            "IRREGULAR" -> Irregular
            "NOT_DETECTED" -> NotDetected
            "INCONCLUSIVE" -> Inconclusive
            "LOW" -> Low
            "VERY_LOW" -> VeryLow
            "FIRED" -> Fired
            null -> None
            else -> Unknown(raw)
        }
    }
}

/** One recording with its curve, in microvolts and thinned out for a screen. */
@Serializable
data class EcgDetailDTO(
    val recordedAt: WireDate,
    val durationSeconds: Double? = null,
    val samplingFrequency: Double? = null,
    val averageHeartRate: Double? = null,
    val lead: String? = null,
    val classification: String? = null,
    val source: String? = null,
    val samples: List<Double>,
    val decimated: Boolean,
) {
    val verdict: EcgClassification
        get() = EcgClassification.of(raw = classification)
}
