package dev.healthlog.android.models.labs

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/** The refusals about lab values for which the app has its own sentence. */
object LabsRefusal {
    const val unitMismatch = "labs.unit.mismatch"
    const val aliasTaken = "labs.biomarker.alias.taken"
    const val markerNotFound = "labs.biomarker.notFound"
    const val mergeUnitMismatch = "labs.biomarker.merge.unitMismatch"
    const val mergeInvalid = "labs.biomarker.merge.invalid"

    /** Null for anything else; the caller then keeps its general text. */
    fun sentence(error: Throwable): String? = when (error) {
        is HLError.RefusedWithReason -> when (error.code) {
            unitMismatch -> unitMismatchSentence(reason = error.reason)
            aliasTaken -> localized("labs.refusal.aliasTaken %@", error.reason)
            markerNotFound -> localized("labs.refusal.merged")
            else -> null
        }
        is HLError.Server -> when (error.code) {
            mergeUnitMismatch -> localized("labs.refusal.mergeUnitMismatch")
            mergeInvalid -> localized("labs.refusal.mergeInvalid")
            else -> null
        }
        else -> null
    }

    fun unitMismatchSentence(reason: String): String = when (reason) {
        "unknown_analyte" -> localized("labs.refusal.unit.unknownAnalyte")
        "unknown_unit" -> localized("labs.refusal.unit.unknownUnit")
        "not_finite" -> localized("labs.refusal.unit.notFinite")
        else -> localized("labs.refusal.unit.general")
    }

    /** The marker another one was merged into. */
    fun mergedTarget(of: Throwable): String? = (of as? HLError.RefusedWithReason)?.takeIf { it.code == markerNotFound }?.reason
}
