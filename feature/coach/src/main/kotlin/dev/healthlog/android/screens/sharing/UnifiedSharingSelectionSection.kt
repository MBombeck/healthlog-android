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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLColor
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

/** What goes out: how many parts are ticked, both ways to tick them all at once, and the list itself behind a row. */
@Composable
internal fun UnifiedSharingSelectionSection(store: UnifiedSharingStore) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    when (val phase = store.phase) {
        ReportSelectionStore.Phase.Idle, ReportSelectionStore.Phase.Loading -> HLInlineProgress(localizedString("report.selection.loading"))
        is ReportSelectionStore.Phase.Unavailable -> Unavailable(phase.why, store)
        ReportSelectionStore.Phase.Ready -> SelectionBody(store)
    }
}

/** Without the names of the server there is nothing to choose from: a list this app made up would promise what no report holds. */
@Composable
private fun Unavailable(reason: ReportSelectionStore.Unavailability, store: UnifiedSharingStore) {
    when (reason) {
        is ReportSelectionStore.Unavailability.LoadFailed -> Text(reason.message, HLTextRole.note, status = HLColor.statusBad)
        ReportSelectionStore.Unavailability.NoVocabulary -> Text(localizedString("report.selection.noVocabulary"), HLTextRole.note)
    }
    HLButton(localizedString("report.selection.retry"), Modifier.testTag("sharing.unified.retry"), variant = HLButton.Variant.secondary) { Task { store.reload() } }
}

@Composable
private fun SelectionBody(store: UnifiedSharingStore) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    Text(UnifiedSharingCopy.countSummary(store), HLTextRole.note, Modifier.testTag("sharing.unified.summary"))
    store.profile.notice?.let { Caption(UnifiedSharingCopy.noticeText(it, store.profile)) }
    if (store.droppedForForm.isNotEmpty()) Caption(UnifiedSharingCopy.droppedSummary(store), Modifier.testTag("sharing.unified.dropped"))
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLButtonPair(
            primary = {
                HLButton(localizedString("sharing.unified.selectAll"), Modifier.testTag("sharing.unified.selectAll"), variant = HLButton.Variant.secondary) {
                    store.selectAll()
                    isExpanded = true
                }
            },
            secondary = {
                HLButton(
                    localizedString("sharing.unified.clear"), Modifier.testTag("sharing.unified.clear"), variant = HLButton.Variant.secondary, enabled = store.chosen.isNotEmpty(),
                    action = store::clearSelection,
                )
            },
        )
        // Said while it is true, not as a standing warning.
        if (store.offeredLeaves.isNotEmpty() && store.offeredLeaves.all(store::isChosen)) {
            Text(
                localizedString("sharing.unified.selectAll.consequence"), Modifier.testTag("sharing.unified.selectAll.consequence"), Font.hlCaption, HLText.tertiary,
            )
        }
    }
    val state = localizedString(if (isExpanded) "Expanded" else "Collapsed")
    HLRowButton({ isExpanded = !isExpanded }, Modifier.testTag("sharing.unified.disclose").semantics { stateDescription = state }) {
        HLRow(localizedString("sharing.unified.disclose"), accessory = HLRowAccessory.Expand(isExpanded))
    }
    if (isExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            for (leaf in store.offeredLeaves) {
                key(leaf) {
                    HLChoiceRow(
                        ReportLeafDisplay.label(`for` = leaf, labels = store.profile.labels), modifier = Modifier.testTag("sharing.unified.leaf.$leaf"),
                        isSelected = store.isChosen(leaf), mode = HLChoiceRow.Mode.multiple, wraps = true,
                    ) { store.toggle(leaf) }
                }
            }
        }
    }
}

/** The small quiet sentence under a control. */
@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) = Text(text, modifier, Font.hlCaption, HLText.secondary)

// inlined: loadingRow, bulkControls, leafRow: the parts above
// inlined: HLSpace.sm 0 of 1, role note 3 of 4: HLInlineProgress draws the row that loads
// inlined: font hlCaption 2 of 3: Caption draws both
