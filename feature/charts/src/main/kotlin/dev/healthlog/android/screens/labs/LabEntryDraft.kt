package dev.healthlog.android.screens.labs

import java.time.Instant

/** The fields of the form for a new reading, and which of them stay for the next one of the same report. */
data class LabEntryDraft(
    val takenAt: Instant,
    val resultType: LabResultType = LabResultType.numeric,
    val selectedBiomarkerID: String? = null,
    val analyte: String = "",
    val unit: String = "",
    /** Belongs to the analyte, so it goes with it. */
    val noUnit: Boolean = false,
    /** The unit the report printed, for a linked marker. */
    val printedUnit: String = "",
    val valueText: String = "",
    /** Apart from [valueText], so that switching never turns "72,4" into a result in words. */
    val qualitativeText: String = "",
    val referenceLowText: String = "",
    val referenceHighText: String = "",
    val panel: String = "",
    val note: String = "",
) {
    /** A report is ten to twenty values of one draw: its time stays, and its kind of result. The rest belongs to the value just saved. */
    fun resetForNextValue() = LabEntryDraft(takenAt = takenAt, resultType = resultType)
}
