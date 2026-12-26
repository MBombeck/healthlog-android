package dev.healthlog.android.screens.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ReportLeafDisplay
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.Task

/** The first question, what rides: how much is chosen, everything or nothing in one tap, and the list of the parts behind a row. */
@Composable
fun UnifiedSharingSelectionSection(store: UnifiedSharingStore) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    when (val phase = store.phase) {
        ReportSelectionStore.Phase.Idle, ReportSelectionStore.Phase.Loading -> HLInlineProgress(localizedString("report.selection.loading"))
        is ReportSelectionStore.Phase.Unavailable -> Unavailable(phase.why, store)
        ReportSelectionStore.Phase.Ready -> SelectionBody(store)
    }
}

/** Never a list of this app instead: only the server knows what a report has. */
@Composable
private fun Unavailable(why: ReportSelectionStore.Unavailability, store: UnifiedSharingStore) {
    when (why) {
        is ReportSelectionStore.Unavailability.LoadFailed -> HLFormErrorText(why.message)
        ReportSelectionStore.Unavailability.NoVocabulary -> Text(localizedString("report.selection.noVocabulary"), HLTextRole.note)
    }
    HLButton(localizedString("report.selection.retry"), Modifier.testTag("sharing.unified.retry"), variant = HLButton.Variant.secondary) { Task { store.reload() } }
}

@Composable
private fun SelectionBody(store: UnifiedSharingStore) {
    // "Select everything" opens the list it has just filled.
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    Text(UnifiedSharingCopy.countSummary(store), HLTextRole.note, Modifier.testTag("sharing.unified.summary"))
    store.profile.notice?.let { Caption(UnifiedSharingCopy.noticeText(it, store.profile)) }
    if (store.droppedForForm.isNotEmpty()) Caption(UnifiedSharingCopy.droppedSummary(store), Modifier.testTag("sharing.unified.dropped"))
    BulkControls(store) { isExpanded = true }
    HLRowButton({ isExpanded = !isExpanded }, Modifier.testTag("sharing.unified.disclose")) {
        HLRow(localizedString("sharing.unified.disclose"), accessory = HLRowAccessory.Expand(isExpanded))
    }
    if (isExpanded) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            for (leaf in store.offeredLeaves) {
                key(leaf) {
                    HLChoiceRow(
                        ReportLeafDisplay.label(leaf, store.profile.labels), modifier = Modifier.testTag("sharing.unified.leaf.$leaf"), isSelected = store.isChosen(leaf), mode = HLChoiceRow.Mode.multiple,
                    ) { store.toggle(leaf) }
                }
            }
        }
    }
}

/** What "everything" means is said once it is true. */
@Composable
private fun BulkControls(store: UnifiedSharingStore, expand: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    HLButtonPair(
        primary = {
            HLButton(localizedString("sharing.unified.selectAll"), Modifier.testTag("sharing.unified.selectAll"), variant = HLButton.Variant.secondary) {
                store.selectAll()
                expand()
            }
        },
        secondary = {
            HLButton(
                localizedString("sharing.unified.clear"), Modifier.testTag("sharing.unified.clear"), variant = HLButton.Variant.secondary, enabled = store.chosen.isNotEmpty(), action = store::clearSelection,
            )
        },
    )
    if (store.offeredLeaves.isNotEmpty() && store.offeredLeaves.all(store::isChosen)) {
        Caption(localizedString("sharing.unified.selectAll.consequence"), Modifier.testTag("sharing.unified.selectAll.consequence"), HLText.tertiary)
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier, color: Color = HLText.secondary) = Text(text, modifier, font = Font.hlCaption, foregroundStyle = color)

// inlined: loadingRow, unavailable, selectionBody, bulkControls, leafRow: above
// inlined: HLSpace.sm 0 of 1, t_expanded_e72d, t_collapsed_b322: HLRowAccessory.Expand
// inlined: role note 2 of 4, font hlCaption 1 of 3: HLInlineProgress and Caption
