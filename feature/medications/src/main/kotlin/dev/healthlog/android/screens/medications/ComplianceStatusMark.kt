package dev.healthlog.android.screens.medications

import dev.healthlog.android.stores.MedicationDetailStore

/** The signs for taken, partly and missed, one source for every surface, so they differ without their colour. */
object ComplianceStatusPalette {
    /** From `ComplianceHeatmapSection.swift`. */
    enum class Status { none, taken, partial, missed }

    /** Without [showsShape] a plain dot, the quiet choice of the heatmap. */
    fun symbol(`for`: Status, showsShape: Boolean = true): String = when (`for`) {
        Status.none -> "minus"
        Status.taken -> "circle.fill"
        Status.partial -> if (showsShape) "circle.dashed" else "circle.fill"
        Status.missed -> if (showsShape) "xmark.circle.fill" else "circle.fill"
    }

    /** On time is taken, late is partly. */
    fun status(`for`: MedicationDetailStore.VerlaufGlyph): Status = when (`for`) {
        MedicationDetailStore.VerlaufGlyph.onTime -> Status.taken
        MedicationDetailStore.VerlaufGlyph.late -> Status.partial
        MedicationDetailStore.VerlaufGlyph.missed -> Status.missed
        MedicationDetailStore.VerlaufGlyph.noSchedule -> Status.none
    }
}
// omitted: ComplianceStatusMark, legendStatuses, legendLabel, side: the squares of the heatmap and their legend, with the heatmap
