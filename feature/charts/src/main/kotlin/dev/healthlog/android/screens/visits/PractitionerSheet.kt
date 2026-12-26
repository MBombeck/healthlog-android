package dev.healthlog.android.screens.visits

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.PractitionerDraft
import dev.healthlog.android.models.PractitionerEntry
import dev.healthlog.android.models.PractitionerSuggestions
import dev.healthlog.android.models.PractitionerWrite
import dev.healthlog.android.screens.labs.LabPanelSuggestions
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.PractitionersStore

/** What the sheet holds, kept through a try that fails. */
private class PractitionerSheetState(val store: PractitionersStore, val entry: PractitionerEntry?, val onSaved: (PractitionerEntry) -> Unit) {
    val initial = PractitionerDraft.of(entry)
    var draft by mutableStateOf(initial)
    var suggestions by mutableStateOf(PractitionerSuggestions.none)
    var saveError: String? by mutableStateOf(null)

    /** As the server has it; null until a new one is saved. */
    private var saved: PractitionerEntry? = entry
    private val attempt = CreateAttempt<PractitionerWrite>()

    suspend fun save(): Boolean {
        saveError = null
        if (!draft.canSave) return false
        if (saved == null) {
            val body = draft.createBody() ?: return false
            if (!keep(store.create(body, attempt))) return false
            if (attempt.filed == body) return finish()
            // An earlier try had landed after all: what changed since follows.
        }
        val current = saved ?: return false
        val patch = draft.patch(from = PractitionerDraft.of(current))
        if (patch.isEmpty) return finish()
        return keep(store.update(current.id, patch)) && finish()
    }

    private fun finish(): Boolean {
        saved?.let(onSaved)
        return true
    }

    private fun keep(result: PractitionersStore.SaveResult): Boolean = when (result) {
        is PractitionersStore.SaveResult.Saved -> {
            saved = result.entry
            true
        }
        is PractitionersStore.SaveResult.Refused -> {
            saveError = result.sentence
            false
        }
    }
}

/**
 * One entry of the address book: a name or a practice is enough. While a new
 * one is typed the practices and specialties known already stand under their
 * field, and a known practice brings its address and phone.
 */
@Composable
fun PractitionerSheet(store: PractitionersStore, entry: PractitionerEntry?, onSaved: (PractitionerEntry) -> Unit = {}) {
    val state = remember { PractitionerSheetState(store, entry, onSaved) }
    if (entry == null) LaunchedEffect(state) { state.suggestions = store.suggestions() }
    val action = if (entry == null) HLSheetAction.add(state.draft.canSave) { state.save() } else HLSheetAction.save(state.draft.canSave) { state.save() }
    HLSheetScaffold(localizedString(if (entry == null) "practitioners.createTitle" else "practitioners.editTitle"), action = action, isDirty = state.draft != state.initial) {
        HLForm(Modifier.testTag("practitioners.sheet")) {
            state.WhoSection()
            state.ContactSection()
            state.saveError?.takeIf { it.isNotEmpty() }?.let { HLFormErrorText(it) }
        }
    }
}

@Composable
private fun PractitionerSheetState.WhoSection() = Section(footer = { if (!draft.canSave) Text(localizedString("practitioners.form.hint")) }) {
    Field("Name", draft.name, PractitionerDraft.Limit.name, "practitioners.field.name", KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next)) { draft = draft.copy(name = it) }
    Field("visits.field.specialty", draft.specialty, PractitionerDraft.Limit.specialty, "practitioners.field.specialty") { draft = draft.copy(specialty = it) }
    PractitionerSuggestionChips(suggestions.specialties, draft.specialty) { draft = draft.copy(specialty = it) }
    val setPractice: (String) -> Unit = { draft = draft.settingPractice(it, known = suggestions.practices) }
    Field("visits.field.practice", draft.practice, PractitionerDraft.Limit.practice, "practitioners.field.practice", onChange = setPractice)
    PractitionerSuggestionChips(suggestions.practices.map { it.practice }, draft.practice, setPractice)
}

@Composable
private fun PractitionerSheetState.ContactSection() = Section {
    Field(
        "practitioners.field.phone", draft.phone, PractitionerDraft.Limit.phone, "practitioners.field.phone", KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
    ) { draft = draft.copy(phone = it) }
    Field("Address", draft.location, PractitionerDraft.Limit.location, "practitioners.field.address", grows = true) { draft = draft.copy(location = it) }
    Field("Note", draft.note, PractitionerDraft.Limit.note, "practitioners.field.note", grows = true) { draft = draft.copy(note = it) }
}

@Composable
private fun Field(key: String, text: String, limit: Int, tag: String, keyboard: KeyboardOptions = sentences, grows: Boolean = false, onChange: (String) -> Unit) = HLFormField(localizedString(key)) {
    TextField(
        "", text, { onChange(VisitDraft.capped(it, limit)) }, Modifier.testTag(tag), growsVertically = grows, minLines = 1, maxLines = if (grows) 6 else 1,
        keyboardOptions = if (grows) keyboard.copy(imeAction = ImeAction.Default) else keyboard,
    )
}

private val sentences = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next)

object PractitionerSuggestionChips {
    const val limit = 4

    /** Only while something is typed, and never the text that stands there already. */
    fun shown(known: List<String>, typed: String): List<String> {
        if (PractitionerDraft.cleaned(typed) == null) return emptyList()
        val hits = LabPanelSuggestions.matches(typed = typed, panels = known, limit = limit)
        return if (hits.any { LabPanelSuggestions.same(typed, it) }) emptyList() else hits
    }
}

@Composable
private fun PractitionerSuggestionChips(known: List<String>, typed: String, choose: (String) -> Unit) {
    val shown = PractitionerSuggestionChips.shown(known, typed)
    if (shown.isNotEmpty()) HLFlowLayout { for (word in shown) HLChip(word, isSelected = false, Modifier.testTag("practitioners.suggestion")) { choose(word) } }
}

// omitted: nameFocused, focusDelay: a field that takes the keyboard by itself covers half the form on Android
