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
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.stores.FamilyHistoryStore
import dev.healthlog.android.util.localized

/** The conditions in the family, one row for each relative and condition. */
@Composable
fun FamilyHistoryListScreen(store: FamilyHistoryStore, onBack: () -> Unit) {
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<FamilyHistoryEntryDTO?>(null) }
    var didAppear by rememberSaveable { mutableStateOf(false) }
    val reload: suspend () -> Unit = { store.load() }

    LaunchedEffect(Unit) {
        didAppear = true
        reload()
    }

    HLNavigationPage(
        onBack,
        title = localizedString("familyHistory.list.title"),
        actions = HLTabHeaderActions(HLTabHeaderAction.add(localizedString("familyHistory.add.title"), "familyHistory.toolbar.add") { showAddSheet = true }),
    ) {
        HLAsyncListScreen(
            phase = phase(store, didAppear, reload),
            refresh = reload,
            loading = { HLAsyncListSkeletonRows() },
            empty = {
                HLEmptyState(
                    "figure.2.and.child.holdinghands", localizedString("familyHistory.empty.title"), message = localizedString("familyHistory.empty.subtitle"),
                )
            },
        ) {
            Section {
                for (record in store.records) key(record.id) { Row(record, store) { editingRecord = record } }
            }
            Section(footer = { HLSyncStatusFooter(screenLoading = store.isLoading) }) {}
        }
    }

    Sheet(showAddSheet, { showAddSheet = false }) { FamilyHistoryEditorSheet(store, record = null) }
    Sheet(editingRecord, { editingRecord = null }) { record -> FamilyHistoryEditorSheet(store, record) }
}

private fun phase(store: FamilyHistoryStore, didAppear: Boolean, reload: suspend () -> Unit): HLAsyncListPhase = when {
    store.records.isNotEmpty() -> HLLoadPhase.Loaded
    !didAppear || store.isLoading -> HLLoadPhase.Loading
    store.lastError != null -> HLLoadPhase.Error(reload)
    else -> HLLoadPhase.Empty
}

/** The store keeps the way back, so the row goes at once with the undo hint. */
@Composable
private fun Row(record: FamilyHistoryEntryDTO, store: FamilyHistoryStore, edit: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.undoable { store.delete(record, undoMessage = localized("familyHistory.delete.undo")) },
    also = listOf(HLSwipeAction(localizedString("familyHistory.edit.action"), "pencil", action = edit)),
) { row -> HLRowButton(edit, row) { FamilyHistoryRow(record) } }

/** The condition, and one line with the relative and the age. */
@Composable
fun FamilyHistoryRow(record: FamilyHistoryEntryDTO, modifier: Modifier = Modifier) {
    val accessibilityText = localizedString("familyHistory.row.a11y", record.relationship.localizedLabel, record.condition)
    HLRow(
        record.condition,
        modifier.clearAndSetSemantics { contentDescription = accessibilityText },
        detail = HLRowDetail.joined(RecordsRowContent.familyDetailParts(record)),
    )
}
