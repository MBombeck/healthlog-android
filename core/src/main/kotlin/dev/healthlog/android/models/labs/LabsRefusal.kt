package dev.healthlog.android.models.labs

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.equalsFolded
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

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

    /** The marker took another unit since the reading was opened. Nothing was written. */
    const val unitMoved = "biomarkers.unit.moved"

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
            else -> unitsSentence(`for` = error)
        }
        is HLError.Server -> when (error.code) {
            mergeUnitMismatch -> localized("labs.refusal.mergeUnitMismatch")
            mergeInvalid -> localized("labs.refusal.mergeInvalid")
            unitLocked -> localized("labs.refusal.unitLocked")
            unitUnset -> localized("labs.refusal.unitUnset")
            unitMoved -> localized("labs.refusal.unitMoved")
            else -> unitsSentence(`for` = error)
        }
        else -> null
    }

    /** About the further units of a marker. Names the unit where the server does. */
    internal fun unitsSentence(`for`: HLError): String? = when (`for`) {
        is HLError.RefusedWithReason -> when (`for`.code) {
            unitsSameAsMarker -> localized("labs.units.sameAsMarker %@", LabUnit.display(`for`.reason))
            unitsDuplicate -> localized("labs.units.duplicate %@", LabUnit.display(`for`.reason))
            else -> null
        }
        is HLError.Server -> when (`for`.code) {
            unitsSameAsMarker -> localized("labs.units.sameAsMarker.unnamed")
            unitsDuplicate -> localized("labs.units.duplicate.unnamed")
            unitsMarkerUnitUnset -> localized("labs.units.markerUnitUnset")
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

    /** The sentence for a row the commit of a scan left out. A repeat needs none: the row carries its badge. */
    fun skippedSentence(reason: String): String? = when (reason) {
        "unit_mismatch" -> unitMismatchSentence(reason = "")
        "unknown_biomarker" -> localized("labs.refusal.merged")
        else -> null
    }

    fun isMarkerUnitMoved(error: Throwable): Boolean = (error as? HLError.Server)?.code == unitMoved

    fun isMarkerUnitUnset(error: Throwable): Boolean = (error as? HLError.Server)?.code == unitUnset

    /** The marker whose unit is missing: the linked one, else the one the typed name stands for, as the server finds it. */
    fun markerNeedingUnit(linkedId: String?, analyte: String, `in`: List<BiomarkerDTO>): BiomarkerDTO? {
        if (linkedId != null) return `in`.firstOrNull { it.id == linkedId }
        val wanted = analyte.trimmingWhitespaces()
        if (wanted.isEmpty()) return null
        return `in`.firstOrNull { it.name.equalsFolded(wanted) || it.aliases.any { alias -> alias.equalsFolded(wanted) } }
    }

    /** The marker another one was merged into. */
    fun mergedTarget(of: Throwable): String? = (of as? HLError.RefusedWithReason)?.takeIf { it.code == markerNotFound }?.reason
}
