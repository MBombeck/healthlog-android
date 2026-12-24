package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog

/** The last entries on a page about the mood, and the way to all of them. */
@Composable
fun MoodRecentSection(entries: List<MoodEntry>, totalCount: Int, catalog: MoodTagCatalog, onEdit: (MoodEntry) -> Unit, onShowAll: () -> Unit) {
    if (entries.isEmpty()) return
    val editHint = localizedString("Double-tap to edit")
    val allHint = localizedString("Opens the full history")
    MoodSectionGap(after = HLSpace.sm) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            HLSectionHeader(localizedString("Recent entries"), rank = HLSectionRank.area)
            HLCard(layout = HLCardLayout.rows) {
                for (entry in entries) {
                    key(entry.id) { HLRowButton({ onEdit(entry) }, Modifier.semantics { onClick(editHint) { onEdit(entry); true } }) { MoodEntryRow(entry, catalog) } }
                }
            }
            if (totalCount > entries.size) HLLinkButton(localizedString("Show all"), Modifier.semantics { onClick(allHint) { onShowAll(); true } }) { onShowAll() }
        }
    }
}
