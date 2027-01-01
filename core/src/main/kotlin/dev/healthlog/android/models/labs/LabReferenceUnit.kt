package dev.healthlog.android.models.labs

/**
 * The one unit the readings of a marker are compared in. A reading in any other
 * is a number on another scale: it is listed, and no chart, figure or bar takes
 * it. The server sends one without a unit where it cannot say which it is in.
 */
data class LabReferenceUnit(val unit: String) {
    /** Two without a unit are alike, whether they say so ("1") or not. Words are on no scale and disturb none. */
    fun covers(row: LabResultDTO): Boolean = when {
        row.value == null -> true
        isMissing(row) -> false
        LabUnit.isNoUnit(row.unit) && LabUnit.isNoUnit(unit) -> true
        else -> LabUnit.sameSpelling(row.unit, unit)
    }

    fun comparable(rows: List<LabResultDTO>): List<LabResultDTO> = rows.filter(::covers)

    /** As the server says, a bound in words ("<5") included. Else a number that says no unit under a marker that has one; "1" is a statement and not a gap. */
    fun isMissing(on: LabResultDTO): Boolean = on.unitMissing ?: (on.value != null && on.unit.isBlank() && !LabUnit.isNoUnit(unit))

    companion object {
        /** The marker's, "1" included. Without one that of the newest reading that has one; [rows] are all there are, newest first, so the period does not change it. */
        fun of(marker: BiomarkerDTO?, rows: List<LabResultDTO>): LabReferenceUnit =
            LabReferenceUnit(marker?.unit?.ifBlank { null } ?: rows.firstOrNull { it.value != null && it.unit.isNotBlank() }?.unit.orEmpty())
    }
}
