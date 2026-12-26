package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.stores.InjectionSitePrefsStore

/**
 * The journals of a GLP-1 medication: the steps of the dose, the side effects,
 * the pens, and where the last dose went in. A journal without entries is a row
 * of one card, not a card saying that it is empty.
 */
@Composable
fun GLP1DetailStack(
    titrationStore: TitrationLadderStore,
    sideEffectsStore: SideEffectsLogbookStore,
    penInventoryStore: PenInventoryStore,
    injectionSiteStore: InjectionSiteStore,
    injectionPrefs: InjectionSitePrefsStore,
    medication: Medication,
    catalogPrefill: PenInventoryPrefill,
) {
    var addSheet: GLP1AddSheet? by remember { mutableStateOf(null) }
    val titrationEmpty = titrationStore.mergedTimeline.isEmpty()
    val sideEffectsEmpty = sideEffectsStore.entries.isEmpty()
    val pensEmpty = penInventoryStore.pens.isEmpty()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
        if (!titrationEmpty) TitrationLadderSection(titrationStore) { addSheet = GLP1AddSheet.titrationStep }
        if (!sideEffectsEmpty) SideEffectsLogbookSection(sideEffectsStore) { addSheet = GLP1AddSheet.sideEffect }
        if (!pensEmpty) PenInventoryView(penInventoryStore) { addSheet = GLP1AddSheet.pen }
        if (titrationEmpty || sideEffectsEmpty || pensEmpty) {
            HLSectionHeader(localizedString("glp1.add.section.label"), rank = HLSectionRank.area)
            HLCard(layout = HLCardLayout.rows) {
                if (titrationEmpty) GLP1AddRow(localizedString("Add titration step"), "stairs", "glp1.add.titrationStep") { addSheet = GLP1AddSheet.titrationStep }
                if (sideEffectsEmpty) GLP1AddRow(localizedString("Log side effect"), "list.bullet.rectangle", "glp1.add.sideEffect") { addSheet = GLP1AddSheet.sideEffect }
                if (pensEmpty) GLP1AddRow(localizedString("Add pen"), "tray", "glp1.add.pen") { addSheet = GLP1AddSheet.pen }
            }
        }
        InjectionSitePicker(injectionSiteStore, injectionPrefs, medication)
    }
    Sheet(addSheet, { addSheet = null }) { sheet ->
        when (sheet) {
            GLP1AddSheet.pen -> PenInventoryEditSheet(catalogPrefill, onSave = penInventoryStore::add)
            GLP1AddSheet.sideEffect -> SideEffectLogSheet(
                SideEffectChoices.offered(sideEffectsStore.taxonomy, builtIn = SideEffectKind.Category.entries, featureKeys = ServerFeatureKeys.storedValue()),
                onSave = sideEffectsStore::log,
            )
            GLP1AddSheet.titrationStep -> TitrationStepEditSheet(entry = null, onSave = titrationStore::add)
        }
    }
}

enum class GLP1AddSheet { pen, sideEffect, titrationStep }

@Composable
fun GLP1AddRow(title: String, systemImage: String, identifier: String, action: () -> Unit) =
    HLSettingsActionRow(title, HLSettingsActionRow.Presents.create, Modifier.testTag(identifier), icon = systemImage, action = action)

/** A long press on a row of a journal, and the same entries as actions for a screen reader. Without any it is the row alone. */
@Composable
fun Glp1RowActions(markUsedUp: (() -> Unit)? = null, edit: (() -> Unit)? = null, delete: HLDeleteAction? = null, content: @Composable () -> Unit) {
    if (markUsedUp == null && edit == null && delete == null) return content()
    val usedUp = localizedString("Mark as used up")
    val editWord = HLControlWord.edit.text
    val deleteEntry = delete?.let { rememberDeleteMenuEntry(it) }
    ContextMenu(
        menu = {
            if (markUsedUp != null) Button(usedUp, "checkmark.circle", action = markUsedUp)
            if (edit != null) Button(editWord, "pencil", action = edit)
            if (deleteEntry != null) HLDeleteMenuItem(deleteEntry)
        },
        content = content,
    )
}

// inlined: GLP1RowActions, glp1RowActions, runDelete: Glp1RowActions
// inlined: addCard, addSheetContent: GLP1DetailStack
// inlined: id: the sheet is told by its case
