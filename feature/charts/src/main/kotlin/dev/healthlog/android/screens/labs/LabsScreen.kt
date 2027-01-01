package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.displayValue
import dev.healthlog.android.screens.insights.InsightsForegroundReload
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.ModuleOptInPresentation
import dev.healthlog.android.stores.blankAnalyteRows
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.stores.markerSections
import dev.healthlog.android.stores.optInPresentation
import dev.healthlog.android.stores.sortedByDate
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The `@State` of the page. It lives as long as the page is on the stack. */
internal class LabsScreenState(val container: AppContainer) {
    enum class SortMode { byType, chronological }

    val store: LabsStore = container.labsStore
    var sortMode by mutableStateOf(SortMode.byType)
    var openGroups: Map<String, Boolean> by mutableStateOf(emptyMap())
    var showAddSheet by mutableStateOf(false)
    var showScanSheet by mutableStateOf(false)
    var editingResult: LabResultDTO? by mutableStateOf(null)
    private var dismissedLabsPanelDate: String? by mutableStateOf(LabsChangesDismissStore.dismissedPanelDate())

    val phase: HLLoadPhase
        get() = when {
            store.isDisabled -> HLLoadPhase.Empty
            store.labs.isNotEmpty() -> HLLoadPhase.Loaded
            store.isLoading -> HLLoadPhase.Loading
            // Nothing cached and nothing read is no empty list.
            store.lastError != null -> HLLoadPhase.Error { store.load() }
            else -> HLLoadPhase.Empty
        }

    /** What the newest panel changed, until it is closed here or on the account. */
    val changes: InsightsLabsChangesDTO?
        get() = container.overview.clinicalSignalsStore.labsChanges?.takeIf {
            it.hasContent && LabsChangesCard.panelKey(it) != dismissedLabsPanelDate && !LabsChangesAccountHint.isClosed(it.latestDate, container.overview.dismissedHintsStore)
        }

    fun close(changes: InsightsLabsChangesDTO) {
        val key = LabsChangesCard.panelKey(changes)
        dismissedLabsPanelDate = key
        LabsChangesDismissStore.setDismissedPanelDate(key)
        Task { LabsChangesAccountHint.close(changes.latestDate, container.overview.dismissedHintsStore) }
    }

    suspend fun enableAndReload() {
        container.moduleGate.setEnabled(ModuleKey.labs, enabled = true)
        store.load()
    }

    suspend fun delete(row: LabResultDTO) = store.deleteLab(row.id, undoMessage = localized("labs.delete.undo"))
}

/** The laboratory values: one row per marker, or every reading by date. */
@Composable
fun LabsScreen(container: AppContainer, onBack: () -> Unit, open: (Any) -> Unit) {
    val state = rememberPageStore("labs") { LabsScreenState(container) }
    val store = state.store
    LaunchedEffect(state) { store.load() }
    LaunchedEffect(state) {
        if (!container.overview.clinicalSignalsStore.hasSettledOnce) container.overview.clinicalSignalsStore.load()
        // One closed on another device stays closed here.
        container.overview.dismissedHintsStore.refresh()
    }
    InsightsForegroundReload {
        store.load()
        container.overview.clinicalSignalsStore.refresh()
    }
    HLNavigationPage(onBack, title = localizedString("labs.list.title"), actions = state.pageActions(open)) {
        HlPullToRefresh(action = { store.load() }) {
            HLLazyPage {
                when (val phase = state.phase) {
                    HLLoadPhase.Loading -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    HLLoadPhase.Empty -> item(key = "empty") { HLLazyBlock { HlStateFreeArea { state.EmptyRows() } } }
                    is HLLoadPhase.Error -> item(key = "error") { HLLazyBlock { HLAsyncListErrorRow(phase.retry) } }
                    HLLoadPhase.Loaded -> loadedRows(state, open)
                }
            }
        }
    }
    Sheet(state.showAddSheet, { state.showAddSheet = false }) { AddLabResultSheet(store) { container.visitsStore.suggestions(anchor = it) } }
    Sheet(state.editingResult, { state.editingResult = null }) { EditLabResultSheet(store, it) }
    Sheet(state.showScanSheet, { state.showScanSheet = false }) { LabScanSheet(container) }
}

private fun LabsScreenState.pageActions(open: (Any) -> Unit) = HLTabHeaderActions(
    HLTabHeaderAction.more(identifier = "labs.toolbar.more") {
        Button(localized("labs.scan.title"), "doc.viewfinder", identifier = "labs.menu.scan") { showScanSheet = true }
        Button(localized("biomarker.catalog.title"), "list.bullet.rectangle", identifier = "labs.toolbar.catalog") { open(LabCatalogRoute) }
    },
    HLTabHeaderAction.add(localized("labs.add.title"), "labs.toolbar.add") { showAddSheet = true },
)

@Composable
private fun LabsScreenState.EmptyRows() {
    if (store.isDisabled) {
        // A person's own switch is offered; where somebody else decided, the reason of the server stands in its place.
        when (val offer = container.moduleGate.optInPresentation(ModuleKey.labs)) {
            is ModuleOptInPresentation.Explain -> FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = offer.reason)
            ModuleOptInPresentation.OfferOptIn -> LabsOptInView { enableAndReload() }
        }
    } else {
        HLEmptyState("testtube.2", localizedString("labs.empty.title"), message = localizedString("labs.empty.subtitle")) {
            HLButton(localizedString("labs.add.title"), Modifier.testTag("labs.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary) { showAddSheet = true }
        }
    }
}

private fun LazyListScope.loadedRows(state: LabsScreenState, open: (Any) -> Unit) {
    val store = state.store
    state.changes?.let { changes -> item(key = "changes") { HLLazyBlock(Modifier.padding(top = HLSpace.xs, bottom = HLSpace.xs + HLLayout.cardGap)) { LabsChangesCard(changes) { state.close(changes) } } } }
    // The readings are here and true; only what links them is missing.
    if (store.biomarkerCatalogError != null) {
        item(key = "catalog.error") {
            HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { HLErrorState({ store.reloadBiomarkers() }, Modifier.testTag("labs.biomarkerCatalogErrorState"), localizedString("labs.biomarkerCatalog.error.message")) }
        }
    }
    item(key = "sort") {
        HLLazyBlock(Modifier.padding(vertical = HLSpace.xs)) {
            HLAdaptiveSegmentedPicker(
                localizedString("labs.sort.label"), LabsScreenState.SortMode.entries, state.sortMode, { state.sortMode = it },
                { localizedString(if (it == LabsScreenState.SortMode.byType) "labs.sort.byType" else "labs.sort.chronological") }, Modifier.testTag("labs.screen.sortModeSwitch"),
            )
        }
    }
    when (state.sortMode) {
        LabsScreenState.SortMode.byType -> {
            for (section in store.markerSections) markerSection(section, state, open)
            // Readings without a name have no marker to stand under.
            val blank = store.blankAnalyteRows
            if (blank.isNotEmpty()) {
                hlSection(blank, key = { "blank.${it.id}" }, headerKey = "blank", header = { HLSectionHeader(localizedString("labs.analyte.none"), rank = HLSectionRank.group) }) {
                    ResultRow(it, state, open)
                }
            }
        }
        LabsScreenState.SortMode.chronological -> hlSection(store.sortedByDate, key = { it.id }, headerKey = "gap", header = { SectionGap() }) { ResultRow(it, state, open) }
    }
    item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
}

/** A tap opens the reading, the swipe and the menu correct or delete it. */
@Composable
private fun ResultRow(row: LabResultDTO, state: LabsScreenState, open: (Any) -> Unit) =
    HlRowActions(HLDeleteAction.undoable { state.delete(row) }, HLRowEdit(localizedString("labs.edit.action")) { state.editingResult = row }) { modifier ->
        HlRowLink({ open(LabResultRoute(row)) }, modifier.testTag("labs.chronological.item")) { LabResultRow(row, state.store.referenceUnit(row)) }
    }

/** The module is off and the person may turn it on. */
@Composable
fun LabsOptInView(onEnable: suspend () -> Unit) {
    var isEnabling by remember { mutableStateOf(false) }
    HLEmptyState("testtube.2", localizedString("labs.optIn.title"), message = localizedString("labs.optIn.description")) {
        HLButton(
            localizedString("labs.optIn.action"), Modifier.testTag("labs.optIn.enable"), systemImage = "checkmark.circle", variant = HLButton.Variant.secondary, isLoading = isEnabling,
        ) {
            Task {
                isEnabling = true
                onEnable()
                isEnabling = false
            }
        }
    }
}

/** Two sections stand a card gap apart; a section with a head has its room there. */
@Composable
internal fun SectionGap() = Spacer(Modifier.height(HLLayout.cardGap))

/** The marker of a reading says it, and a reading of none is on its own scale. */
internal fun LabsStore.referenceUnit(of: LabResultDTO): LabReferenceUnit = LabReferenceUnit.of(biomarkers.firstOrNull { it.id == of.biomarkerId }, listOf(of))

/** What stands behind a number nobody can read without it. */
internal fun LabReferenceUnit.missingNote(on: LabResultDTO): String? = if (isMissing(on)) localized("labs.unit.missing") else null

internal fun LabReferenceUnit.spokenValue(of: LabResultDTO): String = listOfNotNull(of.displayValue, missingNote(of)).joinToString(", ")

/** A marker: how many values and when the last one was, that value and its verdict. */
@Composable
fun BiomarkerIndexRow(name: String, latest: LabResultDTO, count: Int, reference: LabReferenceUnit) {
    val spoken = localizedString("labs.row.a11y", name, reference.spokenValue(latest), latest.rangeStatus.localizedLabel)
    HLRow(
        name, Modifier.semantics { contentDescription = spoken }, detail = HLRowDetail.text(localizedString("%lld values", count), LabsDateFormat.labDate(latest.takenAt)),
        value = latest.displayValue, status = latest.rangeStatus.rowStatus, valueNote = reference.missingNote(latest),
    )
}

/** A reading: when it was taken, and what the report printed where the server converted. */
@Composable
fun LabResultRow(row: LabResultDTO, reference: LabReferenceUnit) {
    val spoken = localizedString("labs.row.a11y", row.analyte, reference.spokenValue(row), row.rangeStatus.localizedLabel)
    HLRow(
        row.analyte, Modifier.semantics { contentDescription = spoken }, detail = HLRowDetail.joined(LabResultRow.detailParts(row)), value = row.displayValue,
        status = row.rangeStatus.rowStatus, valueNote = reference.missingNote(row),
    )
}

object LabResultRow {
    fun detailParts(row: LabResultDTO): List<String?> = listOf(LabsDateFormat.labDate(row.takenAt), LabConversion(row).convertedLine)
}

// omitted: healthRecordsSection, LabsHealthRecordsCard: laboratory values of Apple's Health Records; Health Connect hands an app no such record
// omitted: listRoot, detailPane, hasDetail, presentedMarker, selectedMarkerActions, selection, tappedReading, markerSheet: the page beside the table of a wide window
// inlined: LabsScreenFactory: the container owns the store
// inlined: sortModeSection, sortModePicker, byTypeRows, chronologicalRows, resultRow, readingActions, deleteRow, countCaption: loadedRows, ResultRow and the rows
// inlined: makeStore: container.labsStore
// inlined: sheet 3 of 4, BiomarkerEditorSheet, BiomarkerAliasesSheet, BiomarkerUnitsSheet, BiomarkerMergeSheet: the page of the marker opens them
// inlined: BiomarkerDetailScreen, BiomarkerHistoryScreen, BiomarkerCatalogScreen, LabResultDetailScreen: LabsDestinations
// inlined: hlSectionRootTitle, HLRowButton, hlFormRowSurface, hlFreeAreaListRow, hlDeleteConfirmation: HLNavigationPage, HlRowLink, hlSection and HlStateFreeArea; the delete of a reading has its undo
// omitted: HLListDetail, hlHoldsPane, hlPaneRow, HLSpace.xs 3 of 4: the page beside the table of a wide window
