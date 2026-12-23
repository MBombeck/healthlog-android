package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull

// Whether the app may write a reading into the phone's health store. A missing
// key is null and not false: an older server says nothing, and "no" would stop
// the write-back against it without a word.

internal fun decodeAppleHealthMirror(from: KeyedDecodingContainer): Boolean? =
    tryOrNull { from.decodeIfPresent<Boolean>("appleHealthMirror") }

/** Of the two halves of a pressure the stricter answer wins. */
internal fun MeasurementWireDTO.Companion.pairedAppleHealthMirror(sys: MeasurementWireDTO, dia: MeasurementWireDTO): Boolean? {
    val systolic = sys.appleHealthMirror ?: return dia.appleHealthMirror
    val diastolic = dia.appleHealthMirror ?: return systolic
    return systolic && diastolic
}
