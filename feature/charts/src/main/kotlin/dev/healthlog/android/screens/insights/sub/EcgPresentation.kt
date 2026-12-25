package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.models.EcgClassification
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** The words of a recording. The result is the one of the device, never an own reading of the curve. */
object EcgPresentation {
    fun resultLabel(`for`: EcgClassification): String = when (`for`) {
        EcgClassification.Irregular -> localized("insights.ecg.result.irregular")
        EcgClassification.NotDetected -> localized("insights.ecg.result.notDetected")
        EcgClassification.Inconclusive -> localized("insights.ecg.result.inconclusive")
        EcgClassification.None -> localized("insights.ecg.result.none")
        EcgClassification.Low -> localized("insights.ecg.result.low")
        EcgClassification.VeryLow -> localized("insights.ecg.result.veryLow")
        EcgClassification.Fired -> localized("insights.ecg.result.fired")
        is EcgClassification.Unknown -> `for`.raw
    }

    fun showsClinicianNote(`for`: EcgClassification): Boolean = `for`.isNonNormalDeviceResult

    fun isOpenable(recording: EcgRecordingDTO): Boolean = recording.hasWaveform

    fun durationValue(seconds: Double?): String = whole("insights.ecg.meta.durationValue %lld", seconds)

    fun bpmValue(bpm: Double?): String = whole("insights.ecg.meta.bpmValue %lld", bpm)

    fun hzValue(hz: Double?): String = whole("insights.ecg.meta.hzValue %lld", hz)

    fun leadValue(lead: String?): String = when {
        lead.isNullOrEmpty() -> localized("insights.ecg.meta.unknown")
        lead.uppercase() == "I" -> localized("insights.ecg.meta.leadSingle")
        else -> lead
    }

    private fun whole(key: String, value: Double?): String = if (value == null) localized("insights.ecg.meta.unknown") else localized(key, value.rounded().toInt())
}
