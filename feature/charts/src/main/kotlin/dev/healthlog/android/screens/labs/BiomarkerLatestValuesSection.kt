package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.displayValue

/** The newest readings under the chart, each a way to its page, and the row to all of them as the last one of the card. */
@Composable
fun BiomarkerLatestValuesSection(
    /** Every reading of the marker, newest first. */
    rows: List<LabResultDTO>,
    /** Those of the chosen period. */
    windowedRows: List<LabResultDTO>,
    title: String,
    reference: LabReferenceUnit,
    open: (Any) -> Unit,
) {
    if (rows.isEmpty()) return
    HLSectionHeader(localizedString("biomarker.detail.latestValues"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("biomarker.detail.latestValues"), layout = HLCardLayout.rows) {
        for (row in BiomarkerLatestValuesSection.latest(rows)) {
            key(row.id) { HlRowLink({ open(LabResultRoute(row)) }, Modifier.testTag("biomarker.detail.latest.${row.id}")) { LabHistoryLine(row, reference) } }
        }
        HlRowLink({ open(LabHistoryRoute(title, windowedRows.ifEmpty { rows }, reference)) }, Modifier.testTag("biomarker.detail.showAll")) {
            HLDrillRow(localizedString("Show all measurements"), windowedRows.size, hasEntriesOutsidePeriod = windowedRows.isEmpty())
        }
    }
}

object BiomarkerLatestValuesSection {
    const val shownCount = 5

    fun latest(rows: List<LabResultDTO>): List<LabResultDTO> = rows.take(shownCount)
}

/** When, what the report printed where the server converted, and the value. */
@Composable
internal fun LabHistoryLine(row: LabResultDTO, reference: LabReferenceUnit) = HLHistoryRow(
    LabsDateFormat.labDate(row.takenAt), row.displayValue, detail = LabConversion(row).convertedLine, status = row.rangeStatus.rowStatus, valueNote = reference.missingNote(row),
)

// inlined: store, LabResultDetailScreen: the row pushes a route, LabsDestinations builds its page
