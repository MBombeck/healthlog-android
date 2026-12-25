package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.HeroItemKind

/**
 * What may stand at the top of the start page: with [asksCard] the categories
 * that may ask, before it the eight of "Worth a look". Nothing chosen is a
 * choice like any other. The server tells an empty list from none at all.
 */
@Composable
fun HeroItemKindSelectionSheet(
    initialSelection: List<HeroItemKind>,
    /** The kinds of the rows, in their order. */
    offered: List<HeroItemKind> = HeroItemKind.railKinds,
    asksCard: Boolean = false,
    onSave: (List<HeroItemKind>) -> Unit,
) {
    var selection by remember { mutableStateOf(initialSelection.toSet()) }
    HLSheetScaffold(
        localizedString(if (asksCard) "daily.morning.toDo" else "settings.dashboard.heroItems.sheetTitle"),
        size = HLSheetSize.Standard,
        action = HLSheetAction.save { onSave(HeroItemKindSelectionSheet.saved(selection, offered = offered, stored = initialSelection)); true },
        isDirty = selection != initialSelection.toSet(),
    ) {
        HLPage {
            HLCard(layout = HLCardLayout.rows) {
                for (kind in offered) {
                    val isSelected = kind in selection
                    HLChoiceRow(title = kind.label, modifier = Modifier.testTag("settings.heroItems.${kind.rawValue}"), isSelected = isSelected, mode = HLChoiceRow.Mode.multiple) {
                        selection = if (isSelected) selection - kind else selection + kind
                    }
                }
            }
            if (asksCard) {
                // What the switches cannot switch off.
                Text(localizedString("settings.dashboard.asks.alwaysShown"), HLTextRole.rowSubtitle, Modifier.padding(top = HLSpace.sm).testTag("settings.heroItems.alwaysShownNote"))
            } else if (selection.isEmpty()) {
                Text(localizedString("With nothing selected, Today shows no highlights at all."), HLTextRole.rowSubtitle, Modifier.padding(top = HLSpace.sm).testTag("settings.heroItems.emptyNote"))
            }
        }
    }
}

object HeroItemKindSelectionSheet {
    /** The offered kinds as chosen, every other as it was: what the sheet does not show it never switches. */
    fun saved(selection: Set<HeroItemKind>, offered: List<HeroItemKind>, stored: List<HeroItemKind>): List<HeroItemKind> =
        HeroItemKind.entries.filter { if (it in offered) it in selection else it in stored }
}

// inlined: row, footnotes: inside the sheet
