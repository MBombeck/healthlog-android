package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.bulkDelete
import dev.healthlog.android.stores.runBulk
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/**
 * What can be done with several documents at once, in the bar at the lower edge:
 * another kind, a condition, delete, and an end to the choice. Delete stands
 * last but one, so a stray tap does not land on it.
 */
@Composable
fun DocumentBulkBar(store: DocumentsStore) {
    var isBusy by remember { mutableStateOf(false) }
    fun run(action: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        Task {
            try {
                action()
            } finally {
                isBusy = false
            }
        }
    }
    val count = store.selection.size
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Text(
            localizedString("documents.selection.count", count), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, font = HLTextRole.rowTitle.font, foregroundStyle = HLText.primary,
        )
        HLIconMenuButton(
            "tag", localizedString("documents.bulk.setKind"),
            menu = { for (kind in DocumentKindMeta.order) Button(DocumentKindMeta.label(kind), DocumentKindMeta.icon(kind), enabled = !isBusy) { run { store.runBulk(DocumentBulkAction.setKind, kind = kind) } } },
            Modifier.testTag("documents.bulk.setKind"),
        )
        val chips = store.conditionChips
        if (chips.isNotEmpty()) {
            HLIconMenuButton(
                "folder.badge.plus", localizedString("documents.bulk.linkCondition"),
                menu = { for (chip in chips) Button(chip.name, enabled = !isBusy) { run { store.runBulk(DocumentBulkAction.linkEpisode, episodeId = chip.episodeId) } } },
                Modifier.testTag("documents.bulk.linkCondition"),
            )
        }
        // Several documents take their links and summaries along: asked first, like a single one.
        val question = if (count == 1) localizedString("documents.detail.deleteConfirm.title") else localizedString("documents.bulk.deleteConfirm.title %lld", count)
        HLDeleteButton(
            HLDeleteButton.Form.icon,
            HLDeleteAction.confirmed(question) {
                isBusy = true
                try {
                    store.bulkDelete { localized("documents.bulk.deleted", it) }
                } finally {
                    isBusy = false
                }
            },
            Modifier.testTag("documents.bulk.delete"), title = localizedString("documents.bulk.delete"), enabled = !isBusy,
        )
        HLIconButton("xmark", localizedString("documents.selection.clear"), Modifier.testTag("documents.selection.clear")) { store.clearSelection() }
    }
}

// inlined: BulkBarIconLabelStyle: HLDeleteButton.Form.icon, the sign alone
// inlined: selectionLabel, deleteQuestion, deleteSelection: above
