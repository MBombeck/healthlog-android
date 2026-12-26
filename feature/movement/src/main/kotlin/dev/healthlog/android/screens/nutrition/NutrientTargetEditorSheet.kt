package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientPersonalTarget
import dev.healthlog.android.models.NutrientTargetDirection
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.entryValue
import dev.healthlog.android.stores.NutrientStore
import dev.healthlog.android.util.LocaleDecimalParser

/** What the sheet of a personal target holds while it is open. */
class NutrientTargetEditorState(private val existing: NutrientPersonalTarget?) {
    data class Draft(val direction: NutrientTargetDirection, val valueText: String)

    private val seeded = Draft(existing?.direction ?: NutrientTargetDirection.target, RecordedNumber.entryText(existing?.value))
    var draft by mutableStateOf(seeded)

    /** The server refused the last try. */
    var saveFailed by mutableStateOf(false)
    val isDirty: Boolean get() = draft != seeded

    /** A value nobody touched stays the stored one to its last digit, also when only the direction changes. */
    val target: NutrientPersonalTarget?
        get() {
            val parsed = NutrientTargetEditorSheet.target(draft.direction, draft.valueText) ?: return null
            return parsed.copy(value = RecordedNumber.entryValue(typed = draft.valueText, prefilled = seeded.valueText, stored = existing?.value, parsed = parsed.value) ?: return null)
        }
}

/** An amount to reach or one to stay under. Whether it is plausible says the server. */
@Composable
fun NutrientTargetEditorSheet(code: NutrientCode, wireUnit: String, store: NutrientStore) {
    val existing = store.personalTarget(code)
    val state = remember { NutrientTargetEditorState(existing) }
    val isSaving = code.rawValue in store.savingTarget
    val dismiss = LocalDismiss.current
    val focus = remember { FocusRequester() }
    HLSheetScaffold(
        localizedString("nutrients.target.editor.title"),
        action = HLSheetAction.save(isEnabled = state.target != null && state.isDirty) {
            val saved = state.target?.let { store.setTarget(it, code) } ?: false
            state.saveFailed = !saved
            saved
        },
        isDirty = state.isDirty,
        isBusy = isSaving,
    ) {
        HLForm {
            Section(header = { HLSectionHeader(NutrientDisplay.name(code)) }) {
                ChoiceRow(state, NutrientTargetDirection.target, localizedString("nutrients.target.direction.target"), localizedString("nutrients.target.direction.target.detail"))
                ChoiceRow(state, NutrientTargetDirection.limit, localizedString("nutrients.target.direction.limit"), localizedString("nutrients.target.direction.limit.detail"))
            }
            Section(footer = { if (state.saveFailed && !isSaving) store.lastError?.let { HLFormErrorText(it) } }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    TextField(
                        localizedString("nutrients.target.editor.value"), state.draft.valueText, { state.draft = state.draft.copy(valueText = it) },
                        Modifier.weight(1f).focusRequester(focus).testTag("nutrients.target.editor.value"),
                        Font.hlBody.monospacedDigit(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Text(NutrientDisplay.unitGlyph(wireUnit), HLTextRole.rowSubtitle)
                }
            }
            if (existing != null) {
                Section {
                    val word = localizedString("nutrients.target.editor.remove")
                    HLDeleteButton(
                        HLDeleteButton.Form.row,
                        HLDeleteAction.confirmed(localizedString("nutrients.target.editor.remove.confirm"), word = word) {
                            val removed = store.setTarget(null, code)
                            state.saveFailed = !removed
                            if (removed) dismiss()
                        },
                        title = word,
                        enabled = !isSaving,
                    )
                }
            }
        }
    }
    HlFocusOnSettle(focus)
}

@Composable
private fun ChoiceRow(state: NutrientTargetEditorState, direction: NutrientTargetDirection, title: String, detail: String) = HLChoiceRow(
    title,
    detail,
    Modifier.testTag("nutrients.target.direction.${direction.rawValue}"),
    isSelected = state.draft.direction == direction,
) { state.draft = state.draft.copy(direction = direction) }

object NutrientTargetEditorSheet {
    /** Null for a text that is no amount above zero. */
    fun target(direction: NutrientTargetDirection, valueText: String): NutrientPersonalTarget? =
        LocaleDecimalParser.parse(valueText)?.takeIf { it.isFinite() && it > 0 }?.let { NutrientPersonalTarget(it, direction) }
}

// inlined: choiceRow, seed, save, parsedTarget, existing, isSaving: NutrientTargetEditorState and the functions above
