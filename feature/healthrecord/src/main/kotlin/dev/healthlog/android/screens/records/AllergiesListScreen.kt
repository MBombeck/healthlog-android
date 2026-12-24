package dev.healthlog.android.screens.records

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.stores.AllergiesStore
import dev.healthlog.android.util.localized

object AllergiesListScreen {
    fun visibleRecords(records: List<AllergyDTO>, includeInactive: Boolean): List<AllergyDTO> =
        if (includeInactive) records else records.filter { it.status == AllergyStatus.active }
}

/** The allergies and intolerances: a switch for the ones that are over, a row each, a swipe that deletes. */
@Composable
fun AllergiesListScreen(store: AllergiesStore, onBack: () -> Unit) {
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<AllergyDTO?>(null) }
    var includeInactive by rememberSaveable { mutableStateOf(true) }
    // Until the first request runs the page says that it loads, not that there is nothing.
    var didAppear by rememberSaveable { mutableStateOf(false) }
    // Always every record: the switch only decides what is shown.
    val reload: suspend () -> Unit = { store.load(includeInactive = true) }

    LaunchedEffect(Unit) {
        didAppear = true
        reload()
    }

    HLNavigationPage(
        onBack,
        title = localizedString("allergies.list.title"),
        actions = HLTabHeaderActions(HLTabHeaderAction.add(localizedString("allergies.add.title"), "allergies.toolbar.add") { showAddSheet = true }),
    ) {
        HLAsyncListScreen(
            phase = phase(store, didAppear, reload),
            refresh = reload,
            loading = { HLAsyncListSkeletonRows() },
            empty = {
                HLEmptyState("allergens", localizedString("allergies.empty.title"), message = localizedString("allergies.empty.subtitle"))
            },
        ) {
            Section {
                Toggle(includeInactive, { includeInactive = it }, Modifier.testTag("allergies.list.showInactiveToggle")) {
                    HLRowTitle(localizedString("allergies.list.showInactive"))
                }
            }
            Section {
                for (record in AllergiesListScreen.visibleRecords(store.records, includeInactive)) {
                    key(record.id) { Row(record, store) { editingRecord = record } }
                }
            }
            Section(footer = { HLSyncStatusFooter(screenLoading = store.isLoading) }) {}
        }
    }

    Sheet(showAddSheet, { showAddSheet = false }) { AllergyEditorSheet(store, record = null) }
    Sheet(editingRecord, { editingRecord = null }) { record -> AllergyEditorSheet(store, record) }
}

private fun phase(store: AllergiesStore, didAppear: Boolean, reload: suspend () -> Unit): HLAsyncListPhase = when {
    store.records.isNotEmpty() -> HLLoadPhase.Loaded
    !didAppear || store.isLoading -> HLLoadPhase.Loading
    store.lastError != null -> HLLoadPhase.Error(reload)
    else -> HLLoadPhase.Empty
}

/** The store keeps the way back, so the row goes at once with the undo hint. */
@Composable
private fun Row(record: AllergyDTO, store: AllergiesStore, edit: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.undoable { store.delete(record, undoMessage = localized("allergies.delete.undo")) },
    also = listOf(HLSwipeAction(localizedString("allergies.edit.action"), "pencil", action = edit)),
) { row -> HLRowButton(edit, row) { AllergyRow(record) } }

/** The substance, one line with type, category and severity, and a status only when it no longer applies. */
@Composable
fun AllergyRow(record: AllergyDTO, modifier: Modifier = Modifier) {
    val accessibilityText = localizedString("allergies.row.a11y", record.substance, record.category.localizedLabel, record.type.localizedLabel)
    HLRow(
        record.substance,
        modifier.clearAndSetSemantics { contentDescription = accessibilityText },
        detail = HLRowDetail.joined(RecordsRowContent.allergyDetailParts(record)),
        status = RecordsRowContent.allergyStatus(record)?.let { HLRowStatus(it) },
    )
}
// inlined: ErrorState: HLAsyncListScreen draws the failed state
