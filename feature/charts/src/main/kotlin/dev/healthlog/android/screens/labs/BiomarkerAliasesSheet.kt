package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLIconButtonSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.cleanAliases
import dev.healthlog.android.stores.setAliases
import dev.healthlog.android.util.localized

/** The other spellings a report may print for a marker: a value read under one of them goes to it. */
@Composable
fun BiomarkerAliasesSheet(store: LabsStore, marker: BiomarkerDTO) {
    var aliases by remember(marker.id) { mutableStateOf(marker.aliases) }
    var draft by remember(marker.id) { mutableStateOf("") }
    var inlineError: String? by remember { mutableStateOf(null) }
    val changed = LabsStore.cleanAliases(aliases) != marker.aliases
    // A spelling that is there already only empties the field.
    val addDraft = {
        aliases = LabsStore.cleanAliases(aliases + draft).takeIf { it.size > aliases.size } ?: aliases
        draft = ""
    }
    val save: suspend () -> Boolean = {
        inlineError = null
        val saved = store.setAliases(aliases, `for` = marker.id)
        if (!saved) inlineError = store.lastError ?: localized("labs.save.failed")
        saved
    }
    HLSheetScaffold(marker.name, action = HLSheetAction.save(changed, save), isDirty = changed) {
        HLForm {
            Section(header = { SentenceHeader(localizedString("labs.aliases.footer")) }) {
                for (alias in aliases) {
                    key(alias) { RemovableRow(alias) { aliases = aliases - alias } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        localizedString("labs.aliases.add.placeholder"), draft, { draft = it }, Modifier.weight(1f).testTag("labs.aliases.field"),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { addDraft() }),
                    )
                    HLIconButton(
                        "plus", localizedString("labs.aliases.add"), Modifier.testTag("labs.aliases.add"), size = HLIconButtonSize.inline, enabled = draft.isNotBlank(), action = addDraft,
                    )
                }
            }
            inlineError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** A line of a list in a form, gone at once and only for good with the save. The sign stands for the pull, which nothing on Android tells of. */
@Composable
internal fun RemovableRow(text: String, remove: () -> Unit) {
    val action = HLDeleteAction.undoable { remove() }
    HlSwipeDelete(action) { row ->
        Row(row.heightIn(min = HLLayout.rowMinHeight), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f))
            HLDeleteButton(HLDeleteButton.Form.remove, action)
        }
    }
}

// inlined: onDelete: RemovableRow
