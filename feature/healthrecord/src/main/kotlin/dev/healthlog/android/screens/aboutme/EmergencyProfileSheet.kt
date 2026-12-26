package dev.healthlog.android.screens.aboutme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.AdvanceDirectiveStatus
import dev.healthlog.android.models.records.EmergencyBloodType
import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyProfileDraft
import dev.healthlog.android.models.records.EmergencyText
import dev.healthlog.android.models.records.OrganDonorStatus
import dev.healthlog.android.stores.EmergencyProfileStore
import dev.healthlog.android.util.prefixCharacters

/** Edits the emergency profile: three choices and three texts. Save is off until something changed, and only the changed fields are sent. */
@Composable
fun EmergencyProfileSheet(store: EmergencyProfileStore, profile: EmergencyProfile) {
    // What the sheet opened with: the store holds the saved one before the sheet is gone.
    val opened = remember { profile }
    var draft by remember { mutableStateOf(EmergencyProfileDraft.of(profile)) }
    val hasChanges = !draft.patch(from = opened).isEmpty
    LaunchedEffect(Unit) { store.clearSaveError() }
    HLSheetScaffold(localizedString("emergencyProfile.title"), action = HLSheetAction.save(isEnabled = hasChanges) { store.save(draft) }, isDirty = hasChanges) {
        HLForm {
            Section(footer = { Text(localizedString("emergencyProfile.usage")) }) {
                Picker("emergencyProfile.bloodType", draft.bloodType, { draft = draft.copy(bloodType = it) }, EmergencyBloodType.choices, opened.bloodType, EmergencyProfileCopy::label)
                Picker("emergencyProfile.organDonor", draft.organDonor, { draft = draft.copy(organDonor = it) }, OrganDonorStatus.choices, opened.organDonor, EmergencyProfileCopy::label)
                Picker(
                    "emergencyProfile.advanceDirective", draft.advanceDirective, { draft = draft.copy(advanceDirective = it) },
                    AdvanceDirectiveStatus.choices, opened.advanceDirective, EmergencyProfileCopy::label,
                )
            }
            TextSection("emergencyProfile.contacts", draft.contacts, { draft = draft.copy(contacts = it) }, opened.contacts, EmergencyProfileDraft.contactsMax)
            TextSection("emergencyProfile.implants", draft.implants, { draft = draft.copy(implants = it) }, opened.implants, EmergencyProfileDraft.implantsMax)
            TextSection("emergencyProfile.note", draft.note, { draft = draft.copy(note = it) }, opened.note, EmergencyProfileDraft.noteMax)
            store.saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

@Composable
private fun <Value : Any> Picker(title: String, selection: Value?, onSelect: (Value?) -> Unit, known: List<Value>, stored: Value?, label: (Value) -> String) =
    HLFormPicker(localizedString(title), selection, onSelect, listOf(null) + EmergencyProfileCopy.choices(known, stored = stored)) {
        if (it == null) localizedString("emergencyProfile.value.none") else label(it)
    }

@Composable
private fun TextSection(title: String, text: String, onChange: (String) -> Unit, stored: EmergencyText, max: Int) {
    val name = localizedString(title)
    Section(
        header = { HLSectionHeader(name) },
        footer = if (stored == EmergencyText.Unreadable) { { Text(localizedString("emergencyProfile.unreadable.hint")) } } else null,
    ) {
        TextField(
            localizedString("$title.placeholder"), text, { onChange(it.prefixCharacters(max)) }, Modifier.semantics { contentDescription = name },
            growsVertically = true, minLines = 2, maxLines = 6,
        )
    }
}
// inlined: choicesSection, picker, textSection: Picker and TextSection
// inlined: HLRowTitle: HLFormPicker
