package dev.healthlog.android.screens.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.shared.animatesRows
import dev.healthlog.android.screens.shared.cleaned
import dev.healthlog.android.stores.FamilyHistoryStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

/** The `@State` of [FamilyHistoryEditorSheet], its rules and its save. */
class FamilyHistoryEditorSheetState(val record: FamilyHistoryEntryDTO?) {
    var relationship by mutableStateOf(record?.relationship ?: FamilyRelationship.mother)
    var condition by mutableStateOf(record?.condition ?: "")
    var hasAgeAtOnset by mutableStateOf(record?.ageAtOnset != null)
    var ageAtOnset by mutableIntStateOf(record?.ageAtOnset ?: 50)
    var note by mutableStateOf(record?.note ?: "")
    private var isSaving by mutableStateOf(false)
    var saveError: String? by mutableStateOf(null)
        private set

    val isEditing: Boolean get() = record != null

    val canSave: Boolean get() = condition.trimmingWhitespaces().isNotEmpty() && !isSaving

    val isDirty: Boolean
        get() = relationship != (record?.relationship ?: FamilyRelationship.mother) ||
            condition != (record?.condition ?: "") ||
            hasAgeAtOnset != (record?.ageAtOnset != null) ||
            (hasAgeAtOnset && ageAtOnset != (record?.ageAtOnset ?: 50)) ||
            note != (record?.note ?: "")

    /** True when the record went out and the sheet may close. */
    suspend fun save(store: FamilyHistoryStore): Boolean {
        isSaving = true
        saveError = null
        try {
            val succeeded = if (isEditing) saveEdit(store) else saveCreate(store)
            if (!succeeded) saveError = store.lastError ?: localized("familyHistory.save.failed")
            return succeeded
        } finally {
            isSaving = false
        }
    }

    private suspend fun saveCreate(store: FamilyHistoryStore): Boolean = store.create(
        FamilyHistoryCreate(
            relationship = relationship,
            condition = condition.trimmingWhitespaces(),
            ageAtOnset = if (hasAgeAtOnset) ageAtOnset else null,
            note = cleaned(note),
        ),
    ) != null

    private suspend fun saveEdit(store: FamilyHistoryStore): Boolean {
        val record = record ?: return false
        val trimmedCondition = condition.trimmingWhitespaces()
        val patch = FamilyHistoryPatch(
            relationship = if (relationship == record.relationship) RecordPatchField.Unchanged else RecordPatchField.Set(relationship),
            condition = if (trimmedCondition == record.condition) RecordPatchField.Unchanged else RecordPatchField.Set(trimmedCondition),
            ageAtOnset = triState(new = if (hasAgeAtOnset) ageAtOnset else null, old = record.ageAtOnset),
            note = triState(new = cleaned(note), old = record.note),
        )
        return store.update(record.id, patch)
    }

    companion object {
        /** What the server takes. */
        val ageRange = 0..120
    }
}

/** Adds an entry of the family history or changes one. */
@Composable
fun FamilyHistoryEditorSheet(
    store: FamilyHistoryStore,
    record: FamilyHistoryEntryDTO?,
    state: FamilyHistoryEditorSheetState = remember { FamilyHistoryEditorSheetState(record) },
) = with(state) {
    val conditionFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    HLSheetScaffold(
        localizedString(if (isEditing) "familyHistory.edit.title" else "familyHistory.add.sheetTitle"),
        action = if (isEditing) HLSheetAction.save(isEnabled = canSave) { save(store) } else HLSheetAction.add(isEnabled = canSave) { save(store) },
        isDirty = isDirty,
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("familyHistory.add.section.about")) }) {
                HLFormPicker(localizedString("familyHistory.field.relationship"), relationship, { relationship = it }, FamilyRelationship.entries) { it.localizedLabel }
                TextField(
                    localizedString("familyHistory.field.condition"), condition, { condition = it }, Modifier.focusRequester(conditionFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { noteFocus.requestFocus() }),
                )
            }
            Section(Modifier.animatesRows(), header = { HLSectionHeader(localizedString("familyHistory.add.section.onset")) }) {
                Toggle(hasAgeAtOnset, { hasAgeAtOnset = it }) { HLRowTitle(localizedString("familyHistory.field.ageAtOnsetToggle")) }
                if (hasAgeAtOnset) {
                    Stepper(
                        ageAtOnset, FamilyHistoryEditorSheetState.ageRange, { ageAtOnset = it }, Modifier.testTag("familyHistory.field.ageAtOnsetStepper"),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                            HLRowTitle(localizedString("familyHistory.field.ageAtOnset"), Modifier.weight(1f))
                            Text("$ageAtOnset", foregroundStyle = HLText.secondary)
                        }
                    }
                }
            }
            Section(header = { HLSectionHeader(localizedString("familyHistory.add.section.note")) }) {
                TextField(
                    localizedString("familyHistory.field.note"), note, { note = it }, Modifier.focusRequester(noteFocus),
                    growsVertically = true, minLines = 2, maxLines = 5,
                )
            }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
        HlFocusOnSettle(conditionFocus)
    }
}
