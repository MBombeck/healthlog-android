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

    /** The readings of a marker lock its unit. One without a unit is never locked. */
    const val unitLocked = "biomarkers.unit.locked"

    /** A reading for a marker without a unit that already holds numbers: first the unit of the marker, then the reading. */
    const val unitUnset = "labs.unit.unset"

    /** Further units need a unit of the marker to point into. */
    const val unitsMarkerUnitUnset = "biomarkers.units.marker_unit_unset"
    const val unitsSameAsMarker = "biomarkers.units.same_as_marker_unit"
    const val unitsDuplicate = "biomarkers.units.duplicate"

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
            unitLocked -> localized("labs.refusal.unitLocked")
            unitUnset -> localized("labs.refusal.unitUnset")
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

    /** What helps is the unit of the marker. */
    fun isMarkerUnitUnset(error: Throwable): Boolean = (error as? HLError.Server)?.code == unitUnset

    // omitted: unitsSentence: names a unit as LabUnit writes it, with the form that keeps further units
    // omitted: markerNeedingUnit: the marker of the reading, with the form that enters one
    /** The marker another one was merged into. */
    fun mergedTarget(of: Throwable): String? = (of as? HLError.RefusedWithReason)?.takeIf { it.code == markerNotFound }?.reason
}
