package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultDetailDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.screens.shared.RelatedRecordsSection
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The `@State` of the page. What the list knew stands at once, the note and the related records come after. */
internal class LabResultDetailState(private val store: LabsStore, private val summary: LabResultDTO) {
    var detail: LabResultDetailDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadError: String? by mutableStateOf(null)
        private set
    var showEdit by mutableStateOf(false)

    /** Every field from the detail once it is here. */
    val shown: LabResultDTO get() = detail?.let(::LabResultDTO) ?: summary
    val conversion: LabConversion get() = LabConversion(shown)

    suspend fun loadDetail() {
        isLoading = true
        loadError = null
        try {
            detail = store.fetchDetail(summary.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            loadError = localized("labs.detail.loadFailed")
        } finally {
            isLoading = false
        }
    }

    suspend fun delete() = store.deleteLab(summary.id, undoMessage = localized("labs.delete.undo"))
}

object LabResultDetailScreen {
    /** The row of the store, so that the form never opens on the values from before the last correction. */
    fun editBase(summary: LabResultDTO, labs: List<LabResultDTO>, id: String): LabResultDTO = labs.firstOrNull { it.id == id } ?: summary

    fun rangeText(low: Double?, high: Double?, unit: String): String? {
        val text = when {
            low != null && high != null -> localized("labs.detail.range.both", RecordedNumber.limitText(low), RecordedNumber.limitText(high))
            low != null -> localized("labs.detail.range.min", RecordedNumber.limitText(low))
            high != null -> localized("labs.detail.range.max", RecordedNumber.limitText(high))
            else -> return null
        }
        return text + LabUnit.suffix(unit)?.let { " $it" }.orEmpty()
    }
}

/** One reading: the figure, its assessment, and where it comes from. */
@Composable
fun LabResultDetailScreen(store: LabsStore, summary: LabResultDTO, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) {
    val state = rememberPageStore("lab.result") { LabResultDetailState(store, summary) }
    LaunchedEffect(state) { state.loadDetail() }
    val delete: suspend () -> Unit = {
        state.delete()
        onBack()
    }
    HLNavigationPage(onBack, title = state.shown.analyte, actions = HLTabHeaderActions(state.more(delete))) {
        HLPage {
            val shown = state.shown
            val reference = store.referenceUnit(shown)
            HLSectionHeader(localizedString("Measurement"), rank = HLSectionRank.area)
            LabReadingHero(
                LabReadingHero.Reading(shown, reference), shown.rangeStatus,
                caption = LabsDateFormat.labDateTime(shown.takenAt), conversion = state.conversion, range = LabReadingHero.Range.of(shown, reference, LabRangeScale.Bounds(shown.referenceLow, shown.referenceHigh)),
            )
            LabAssessment(BiomarkerSeries.referenceText(shown.referenceLow, shown.referenceHigh, shown.unit), shown.rangeStatus, MedicalSourceTopic.LabReferenceRanges)
            state.Background(shown)
            RelatedRecordsSection(state.detail?.related?.items.orEmpty(), openRelated)
            HLSyncStatusFooter(screenLoading = state.isLoading)
        }
    }
    val scope = rememberCoroutineScope()
    Sheet(
        state.showEdit,
        onDismiss = {
            state.showEdit = false
            scope.launch { state.loadDetail() }
        },
    ) { EditLabResultSheet(store, LabResultDetailScreen.editBase(summary, store.labs, summary.id)) }
}

/** The store keeps the way back: the delete asks nothing and offers the undo. */
@Composable
private fun LabResultDetailState.more(delete: suspend () -> Unit): HLTabHeaderAction {
    val entry = rememberDeleteMenuEntry(HLDeleteAction.undoable { delete() })
    return HLTabHeaderAction.more(identifier = "labs.detail.menu") {
        Button(localized("labs.edit.action"), "pencil") { showEdit = true }
        HLDeleteMenuItem(entry)
    }
}

@Composable
private fun LabResultDetailState.Background(shown: LabResultDTO) {
    HLSectionHeader(localizedString("labs.detail.background"), rank = HLSectionRank.area)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLFactGroup {
                LabPanelName.display(shown.panel)?.let { HLFactRow(localizedString("labs.detail.panel"), it) }
                HLFactRow(localizedString("labs.detail.source"), LabUnit.sourceName(shown.source))
            }
            loadError?.let { HLFormErrorText(it) }
        }
    }
    val note = detail?.note
    if (!note.isNullOrEmpty()) HLCard(localizedString("labs.detail.note")) { Text(note, HLTextRole.prose) }
}

// inlined: status, analyte, unit, value, valueText, printedValue, referenceLow, referenceHigh, panel, takenAt, source: shown
// inlined: assessmentSection, backgroundSection: LabAssessment and Background
// inlined: resultID: summary.id
// inlined: LabReferenceSourceLine, HLSpace.sm 1 of 2, biomarker_detail_assessment, labs_detail_reference: LabAssessment, which the page of the marker shows too
