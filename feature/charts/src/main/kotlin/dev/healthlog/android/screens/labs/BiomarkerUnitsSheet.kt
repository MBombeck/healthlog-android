package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.setUnits
import dev.healthlog.android.util.localized

/** The `@State` of the form. */
internal class BiomarkerUnitsState(private val store: LabsStore, val marker: BiomarkerDTO, proposedUnit: String?) {
    private val stored = marker.units.orEmpty()
    var units by mutableStateOf(stored)
    var unitDraft by mutableStateOf(proposedUnit.orEmpty())
    var factorDraft by mutableStateOf("")
    var inlineError: String? by mutableStateOf(null)
        private set
    val changed: Boolean get() = units != stored
    val hasRoom: Boolean get() = units.size < BiomarkerUnitFactor.limit

    /** What is being typed, once both fields read as something. */
    val draft: BiomarkerUnitFactor?
        get() {
            val unit = BiomarkerUnitFactor.cleanUnit(unitDraft) ?: return null
            return BiomarkerUnitFactor.parseFactor(factorDraft)?.let { BiomarkerUnitFactor(unit, it) }
        }

    /** True when it stands in the list. */
    fun addDraft(): Boolean {
        val draft = draft ?: return false
        inlineError = BiomarkerUnitFactor.clash(draft.unit, markerUnit = marker.unit, units = units)
        if (inlineError != null) return false
        units = units + draft
        unitDraft = ""
        factorDraft = ""
        return true
    }

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        inlineError = null
        val saved = store.setUnits(units, editedFrom = stored, `for` = marker.id, into = marker.unit)
        if (!saved) inlineError = store.lastError ?: localized("labs.units.saveError")
        return saved
    }
}

/** The further units of a marker, each with the person's own factor into its unit. The server converts by it. */
@Composable
fun BiomarkerUnitsSheet(store: LabsStore, marker: BiomarkerDTO, proposedUnit: String? = null) {
    val state = remember(marker.id) { BiomarkerUnitsState(store, marker, proposedUnit) }
    HLSheetScaffold(marker.name, action = HLSheetAction.save(state.changed) { state.save() }, isDirty = state.changed) { state.Content() }
}

@Composable
private fun BiomarkerUnitsState.Content() = HLForm {
    Section(header = { SentenceHeader(localizedString("labs.units.header %@", LabUnit.display(marker.unit))) }) {
        for (entry in units) {
            key(entry.unit) { RemovableRow(entry.line(markerUnit = marker.unit)) { units = units - entry } }
        }
    }
    if (hasRoom) AddSection()
    inlineError?.let { Section { HLFormErrorText(it) } }
}

@Composable
private fun BiomarkerUnitsState.AddSection() = Section {
    val focus = remember { FocusRequester() }
    HLFormField(localizedString("labs.units.unitLabel")) {
        TextField(
            localizedString("labs.units.unitPlaceholder"), unitDraft, { unitDraft = it }, Modifier.focusRequester(focus).testTag("labs.units.unitField"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
        )
    }
    HLFormField(localizedString("labs.units.factorLabel")) {
        TextField(
            localizedString("labs.units.factorLabel"), factorDraft, { factorDraft = it }, Modifier.testTag("labs.units.factorField"),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
    }
    draft?.let { Text(it.line(markerUnit = marker.unit), HLTextRole.note) }
    HLSettingsActionRow(localizedString("labs.units.add"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("labs.units.add"), icon = "plus", enabled = draft != null) {
        if (addDraft()) focus.requestFocus()
    }
}

// inlined: canAdd, addSection, onDelete: AddSection and RemovableRow
// inlined: focusedField, Field: the key "next" of the keyboard, and the requester of AddSection
// inlined: LabFormField: HLFormField
