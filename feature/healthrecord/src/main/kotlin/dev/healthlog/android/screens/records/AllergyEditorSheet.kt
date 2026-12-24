package dev.healthlog.android.screens.records

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.AllergySeverity
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.models.records.AllergyType
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.shared.animatesRows
import dev.healthlog.android.screens.shared.cleaned
import dev.healthlog.android.stores.AllergiesStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

/** The `@State` of [AllergyEditorSheet], its rules and its save. */
class AllergyEditorSheetState(val record: AllergyDTO?) {
    var substance by mutableStateOf(record?.substance ?: "")
    var category by mutableStateOf(record?.category ?: AllergyCategory.other)
    var type by mutableStateOf(record?.type ?: AllergyType.allergy)

    /** Null is a choice of its own: no severity recorded. */
    var severity: AllergySeverity? by mutableStateOf(record?.severity)
    var status by mutableStateOf(record?.status ?: AllergyStatus.active)
    private val parsedOnset = record?.onsetAt?.let { RecordsDateFormat.pickerDay(forStoredOnset = it) }
    private val initialHasOnset = parsedOnset != null
    private val initialOnsetAt = parsedOnset ?: HLClock.now()
    var hasOnset by mutableStateOf(initialHasOnset)
    var onsetAt by mutableStateOf(initialOnsetAt)
    var reaction by mutableStateOf(record?.reaction ?: "")
    var note by mutableStateOf(record?.note ?: "")
    private var isSaving by mutableStateOf(false)
    var saveError: String? by mutableStateOf(null)
        private set

    val isEditing: Boolean get() = record != null

    val canSave: Boolean get() = substance.trimmingWhitespaces().isNotEmpty() && !isSaving

    val isDirty: Boolean
        get() = substance != (record?.substance ?: "") ||
            category != (record?.category ?: AllergyCategory.other) ||
            type != (record?.type ?: AllergyType.allergy) ||
            severity != record?.severity ||
            status != (record?.status ?: AllergyStatus.active) ||
            hasOnset != initialHasOnset ||
            (hasOnset && onsetAt != initialOnsetAt) ||
            reaction != (record?.reaction ?: "") ||
            note != (record?.note ?: "")

    /** True when the record went out and the sheet may close. */
    suspend fun save(store: AllergiesStore): Boolean {
        isSaving = true
        saveError = null
        try {
            val succeeded = if (isEditing) saveEdit(store) else saveCreate(store)
            if (!succeeded) saveError = store.lastError ?: localized("allergies.save.failed")
            return succeeded
        } finally {
            isSaving = false
        }
    }

    private suspend fun saveCreate(store: AllergiesStore): Boolean = store.create(
        AllergyCreate(
            substance = substance.trimmingWhitespaces(),
            category = category,
            type = type,
            severity = severity,
            status = status,
            onsetAt = if (hasOnset) RecordsDateFormat.onsetWireValue(forDay = onsetAt) else null,
            reaction = cleaned(reaction),
            note = cleaned(note),
        ),
    ) != null

    private suspend fun saveEdit(store: AllergiesStore): Boolean {
        val record = record ?: return false
        val trimmedSubstance = substance.trimmingWhitespaces()
        val patch = AllergyPatch(
            substance = if (trimmedSubstance == record.substance) RecordPatchField.Unchanged else RecordPatchField.Set(trimmedSubstance),
            category = if (category == record.category) RecordPatchField.Unchanged else RecordPatchField.Set(category),
            type = if (type == record.type) RecordPatchField.Unchanged else RecordPatchField.Set(type),
            severity = triState(new = severity, old = record.severity),
            status = if (status == record.status) RecordPatchField.Unchanged else RecordPatchField.Set(status),
            onsetAt = onsetTriState(record),
            reaction = triState(new = cleaned(reaction), old = record.reaction),
            note = triState(new = cleaned(note), old = record.note),
        )
        return store.update(record.id, patch)
    }

    /** Only a day that differs is written, so an edit elsewhere never moves the onset. */
    private fun onsetTriState(record: AllergyDTO): RecordPatchField<String> {
        val existing = record.onsetAt
        if (!hasOnset) return if (existing == null) RecordPatchField.Unchanged else RecordPatchField.Clear
        if (existing != null && RecordsDateFormat.isSameOnsetDay(storedInstant = existing, asPickedDay = onsetAt)) return RecordPatchField.Unchanged
        return RecordPatchField.Set(RecordsDateFormat.onsetWireValue(forDay = onsetAt))
    }
}

/** Adds an allergy or changes one. */
@Composable
fun AllergyEditorSheet(store: AllergiesStore, record: AllergyDTO?, state: AllergyEditorSheetState = remember { AllergyEditorSheetState(record) }) = with(state) {
    val substanceFocus = remember { FocusRequester() }
    val reactionFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    HLSheetScaffold(
        localizedString(if (isEditing) "allergies.edit.title" else "allergies.add.sheetTitle"),
        action = if (isEditing) HLSheetAction.save(isEnabled = canSave) { save(store) } else HLSheetAction.add(isEnabled = canSave) { save(store) },
        isDirty = isDirty,
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("allergies.add.section.about")) }) {
                TextField(
                    localizedString("allergies.field.substance"), substance, { substance = it }, Modifier.focusRequester(substanceFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { reactionFocus.requestFocus() }),
                )
                HLFormPicker(localizedString("allergies.field.category"), category, { category = it }, AllergyCategory.entries) { it.localizedLabel }
                HLFormPicker(localizedString("allergies.field.type"), type, { type = it }, AllergyType.entries) { it.localizedLabel }
                // A stored grade this app does not know stays a choice, so the form shows it as it is; unchanged, it is not sent.
                val severities = listOf<AllergySeverity?>(null) + AllergySeverity.allCases + listOfNotNull(record?.severity?.takeIf { it == AllergySeverity.unknown })
                HLFormPicker(localizedString("allergies.field.severity"), severity, { severity = it }, severities) {
                    it?.localizedLabel ?: localizedString("allergies.field.severity.none")
                }
                val statuses = AllergyStatus.allCases + listOfNotNull(record?.status?.takeIf { it == AllergyStatus.unknown })
                HLFormPicker(localizedString("allergies.field.status"), status, { status = it }, statuses) { it.localizedLabel }
            }
            Section(Modifier.animatesRows(), header = { HLSectionHeader(localizedString("allergies.add.section.onset")) }) {
                Toggle(hasOnset, { hasOnset = it }) { HLRowTitle(localizedString("allergies.field.onsetToggle")) }
                if (hasOnset) {
                    val range = RecordsDateFormat.onsetRange
                    DatePicker(
                        onsetAt, { onsetAt = it }, displayedComponents = setOf(DatePickerComponent.date), earliest = range.start, latest = range.endInclusive,
                    ) { HLRowTitle(localizedString("allergies.field.onset")) }
                }
            }
            Section(header = { HLSectionHeader(localizedString("allergies.add.section.reaction")) }) {
                TextField(
                    localizedString("allergies.field.reaction"), reaction, { reaction = it }, Modifier.focusRequester(reactionFocus),
                    growsVertically = true, maxLines = 4,
                )
            }
            Section(header = { HLSectionHeader(localizedString("allergies.add.section.note")) }) {
                TextField(
                    localizedString("allergies.field.note"), note, { note = it }, Modifier.focusRequester(noteFocus),
                    growsVertically = true, minLines = 2, maxLines = 5,
                )
            }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
        HlFocusOnSettle(substanceFocus)
    }
}

/** The field of a PATCH from what stands in the form and what the server has. */
fun <T : Any> triState(new: T?, old: T?): RecordPatchField<T> = when {
    new == old -> RecordPatchField.Unchanged
    new == null -> RecordPatchField.Clear
    else -> RecordPatchField.Set(new)
}
