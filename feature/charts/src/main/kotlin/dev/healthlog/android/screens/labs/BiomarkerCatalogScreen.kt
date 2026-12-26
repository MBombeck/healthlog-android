package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.util.localizedCaseInsensitiveOrder

/** The markers of the person, by name, the hidden ones below. A tap opens the editor. */
@Composable
fun BiomarkerCatalogScreen(store: LabsStore, onBack: () -> Unit) {
    var showAddSheet by remember { mutableStateOf(false) }
    var editingMarker: BiomarkerDTO? by remember { mutableStateOf(null) }
    LaunchedEffect(store) { store.reloadBiomarkers() }
    val sorted = remember(store.biomarkers) { store.biomarkers.sortedWith(compareBy(localizedCaseInsensitiveOrder()) { it.name }) }
    val (hidden, visible) = sorted.partition { it.hidden }
    val add = HLTabHeaderAction.add(localizedString("biomarker.add.title"), "biomarker.toolbar.add") { showAddSheet = true }
    HLNavigationPage(onBack, title = localizedString("biomarker.catalog.title"), actions = HLTabHeaderActions(add)) {
        HlPullToRefresh(action = { store.reloadBiomarkers() }) {
            HLLazyPage {
                when {
                    sorted.isNotEmpty() -> {
                        hlSection(visible, key = { it.id }) { MarkerRow(it, store) { editingMarker = it } }
                        hlSection(
                            hidden, key = { it.id }, headerKey = "hidden", header = { HLSectionHeader(localizedString("biomarker.catalog.hidden.section"), rank = HLSectionRank.group) },
                        ) { MarkerRow(it, store) { editingMarker = it } }
                    }
                    store.isLoading -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    // iOS shows "no markers" here as well; a list that could not be read is no empty one.
                    store.biomarkerCatalogError != null -> item(key = "error") {
                        HLLazyBlock { HlStateFreeArea { HLErrorState({ store.reloadBiomarkers() }, message = localizedString("labs.biomarkerCatalog.error.message")) } }
                    }
                    else -> item(key = "empty") {
                        HLLazyBlock {
                            HlStateFreeArea {
                                HLEmptyState(
                                    "list.bullet.rectangle", localizedString("biomarker.empty.title"), Modifier.testTag("biomarker.empty"), localizedString("biomarker.empty.subtitle"),
                                ) {
                                    HLButton(
                                        localizedString("biomarker.add.title"), Modifier.testTag("biomarker.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary,
                                    ) { showAddSheet = true }
                                }
                            }
                        }
                    }
                }
                item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
            }
        }
    }
    Sheet(showAddSheet, { showAddSheet = false }) { BiomarkerEditorSheet(store, existing = null) }
    Sheet(editingMarker, { editingMarker = null }) { BiomarkerEditorSheet(store, existing = it) }
}

/** The server deletes the readings with their marker, so it asks first. */
@Composable
private fun MarkerRow(marker: BiomarkerDTO, store: LabsStore, edit: () -> Unit) {
    val delete = HLDeleteAction.confirmed(localizedString("biomarker.delete.confirm.title"), localizedString("biomarker.delete.keepsHistory")) { store.deleteBiomarker(marker.id) }
    HlSwipeDelete(delete) { row -> HLRowButton(edit, row.testTag("biomarker.catalog.row")) { BiomarkerRow(marker) } }
}

/** The marker over its panel, its unit and its range. */
@Composable
fun BiomarkerRow(marker: BiomarkerDTO) = HLRow(marker.name, detail = HLRowDetail.joined(BiomarkerRow.detailParts(marker)))

object BiomarkerRow {
    fun detailParts(marker: BiomarkerDTO): List<String?> = listOf(LabPanelName.display(marker.panel), LabUnit.standalone(marker.unit), rangeLabel(marker))

    /** Without the unit, which stands beside it. */
    fun rangeLabel(marker: BiomarkerDTO): String? = BiomarkerSeries.referenceText(marker.lowerBound, marker.upperBound, unit = "")
}

// inlined: sortedMarkers, visibleMarkers, hiddenMarkers, markerRow, emptyState: in the page and MarkerRow
// inlined: refresh 1 of 2, HLPage, hlFormRowSurface, hlRefresh: HLLazyPage and HlPullToRefresh
