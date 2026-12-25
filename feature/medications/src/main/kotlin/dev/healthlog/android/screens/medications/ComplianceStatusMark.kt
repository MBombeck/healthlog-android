package dev.healthlog.android.screens.medications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.ResizableImage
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

    val legendStatuses: List<Status> = listOf(Status.taken, Status.partial, Status.missed)

    fun legendLabel(`for`: Status): String = when (`for`) {
        Status.none -> "med.heatmap.status.none"
        Status.taken -> "med.heatmap.legend.taken"
        Status.partial -> "med.heatmap.legend.partial"
        Status.missed -> "med.verlauf.legend.missed"
    }
}

/** One day of the heatmap or one entry of its legend, as large as the room it gets. */
@Composable
fun ComplianceStatusMark(status: ComplianceStatusPalette.Status, modifier: Modifier = Modifier) {
    val symbol = ComplianceStatusPalette.symbol(`for` = status)
    val color = ComplianceStatusPalette.color(`for` = status)
    if (symbol == "circle.fill" || status == ComplianceStatusPalette.Status.none) {
        Box(modifier.aspectRatio(1f).background(color, Circle))
    } else {
        ResizableImage(symbol, modifier.aspectRatio(1f), color)
    }
}
// inlined: side: the modifier
