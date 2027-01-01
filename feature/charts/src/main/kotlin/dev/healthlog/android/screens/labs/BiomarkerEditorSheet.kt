package dev.healthlog.android.screens.labs

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.fromEditor
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.localized

/** The `@State` of the form. */
internal class BiomarkerEditorState(private val store: LabsStore, private val existing: BiomarkerDTO?) {
    /** The fields as they are typed. Equal to those the sheet opened with, nothing was changed. */
    data class Fields(
        val name: String = "",
        val unit: String = "",
        val noUnit: Boolean = false,
        val lowerBound: String = "",
        val upperBound: String = "",
        val panel: String = "",
        val context: String = "",
        val hidden: Boolean = false,
    )

    /** A marker made from a result in words has an empty unit, which opens like "No unit". */
    private val storedWithoutUnit = existing != null && LabUnit.isNoUnit(existing.unit)
    private val initial = existing?.let {
        Fields(
            it.name, if (storedWithoutUnit) "" else it.unit, storedWithoutUnit, RecordedNumber.entryText(it.lowerBound), RecordedNumber.entryText(it.upperBound),
            // The stored panel can be a key ("coagulation"); the field shows its name.
            LabPanelName.display(it.panel).orEmpty(), it.context.orEmpty(), it.hidden,
        )
    } ?: Fields()
    var fields by mutableStateOf(initial)
    var selectedSeedSlug: String? by mutableStateOf(null)
        private set
    var inlineError: String? by mutableStateOf(null)
        private set

    /** Also while a seed without a unit has turned the switch on, so that it can be turned off again. */
    private val offers = storedWithoutUnit || LabUnit.offersNoUnit(current = existing?.unit)
    val offersNoUnit: Boolean get() = offers || fields.noUnit
    val unitEditable: Boolean = LabUnit.markerUnitEditable(stored = existing?.unit)
    val showsUnitLock: Boolean = LabUnit.markerUnitLocks(stored = existing?.unit)
    val customPanels: List<String> get() = store.customPanels
    val isEditing: Boolean get() = existing != null
    private val wireUnit: String? get() = LabUnit.wire(typed = fields.unit, noUnit = fields.noUnit)
    val canSave: Boolean get() = fields.name.isNotBlank() && wireUnit != null
    private val unitChanged: Boolean get() = if (existing == null) wireUnit != null else LabUnit.markerPatchUnit(stored = existing.unit, edited = wireUnit) != null
    val isDirty: Boolean get() = unitChanged || fields.copy(unit = "", noUnit = false) != initial.copy(unit = "", noUnit = false)

    /** Fills the form. Nothing of it is fixed: every field can still be changed. */
    fun choose(seed: BiomarkerSeed?) {
        selectedSeedSlug = seed?.slug
        if (seed == null) return
        val noUnit = LabUnit.isUnity(seed.unit)
        fields = fields.copy(
            name = seed.markerName, unit = if (noUnit) "" else seed.unit, noUnit = noUnit, lowerBound = RecordedNumber.entryText(seed.lowerBound),
            upperBound = RecordedNumber.entryText(seed.upperBound), panel = seed.panel.displayName,
        )
        inlineError = null
    }

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        inlineError = null
        val name = fields.name.trim()
        val panel = LabPanelName.toSave(typed = fields.panel, stored = existing?.panel)
        val context = fields.context.trim()
        val saved = if (existing == null) {
            store.createBiomarker(
                BiomarkerCreate(
                    name, wireUnit.orEmpty(), LocaleDecimalParser.parse(fields.lowerBound), LocaleDecimalParser.parse(fields.upperBound), context.ifEmpty { null }, panel.ifEmpty { null },
                ),
            )
        } else {
            store.updateBiomarker(
                existing.id,
                BiomarkerPatch(
                    name = name,
                    // Only a real change: a new name of a marker without a unit must not send one.
                    unit = LabUnit.markerPatchUnit(stored = existing.unit, edited = wireUnit),
                    // An emptied bound clears the stored one; one that cannot be read leaves it alone.
                    lowerBound = RecordPatchField.fromEditor(fields.lowerBound) { LocaleDecimalParser.parse(it) },
                    upperBound = RecordPatchField.fromEditor(fields.upperBound) { LocaleDecimalParser.parse(it) },
                    context = RecordPatchField.fromEditor(context),
                    panel = RecordPatchField.fromEditor(panel),
                    hidden = fields.hidden,
                    // Beside a new unit the server knows which one the bounds are in.
                    numbersUnit = LabUnit.ofNumbers(existing.unit).takeIf { !unitChanged },
                ),
            )
        }
        if (!saved) inlineError = if (store.lastErrorWasDuplicateName) localized("biomarker.duplicate.error") else store.lastError ?: localized("labs.save.failed")
        return saved
    }
}

/** Makes a marker of the catalogue, or changes the one in [existing]. */
@Composable
fun BiomarkerEditorSheet(store: LabsStore, existing: BiomarkerDTO?) {
    val state = remember(existing?.id) { BiomarkerEditorState(store, existing) }
    HLSheetScaffold(
        localizedString(if (state.isEditing) "biomarker.edit.title" else "biomarker.add.sheetTitle"),
        action = if (state.isEditing) HLSheetAction.save(state.canSave) { state.save() } else HLSheetAction.add(state.canSave) { state.save() },
        isDirty = state.isDirty,
    ) { state.Content() }
}

@Composable
private fun BiomarkerEditorState.Content() = HLForm {
    val focus = remember { FocusRequester() }
    val next = KeyboardOptions(imeAction = ImeAction.Next)
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
    // Only for a new one: an existing marker has its identity, and its history hangs on it.
    if (!isEditing) SeedSection()
    Section(header = { HLSectionHeader(localizedString("biomarker.editor.identity")) }) {
        HLFormField(localizedString("biomarker.editor.name")) {
            TextField(
                localizedString("biomarker.editor.name"), fields.name, { fields = fields.copy(name = it) }, Modifier.focusRequester(focus).testTag("biomarker.editor.name"),
                keyboardOptions = next,
            )
        }
        if (!fields.noUnit) {
            HLFormField(localizedString("biomarker.editor.unit")) {
                TextField(
                    localizedString("labs.unit.placeholder"), fields.unit, { fields = fields.copy(unit = it) }, Modifier.testTag("biomarker.editor.unit"), enabled = unitEditable,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
                )
            }
        }
        if (offersNoUnit) LabNoUnitToggle(fields.noUnit, enabled = unitEditable) { fields = fields.copy(noUnit = it) }
        if (!unitEditable) Text(localizedString("biomarker.editor.unit.waitsForServer"), HLTextRole.note)
        if (showsUnitLock) Text(localizedString("biomarker.editor.unit.lockedHint"), HLTextRole.note, Modifier.testTag("biomarker.editor.unit.lockedHint"))
        HLFormField(localizedString("biomarker.editor.panel")) {
            TextField(localizedString("biomarker.editor.panel"), fields.panel, { fields = fields.copy(panel = it) }, Modifier.testTag("biomarker.editor.panel"), keyboardOptions = next)
        }
        LabPanelSuggestionChips(customPanels, fields.panel) { fields = fields.copy(panel = it) }
    }
    Section(header = { HLSectionHeader(localizedString("biomarker.editor.bounds")) }) {
        HLFormField(localizedString("labs.add.referenceLow")) {
            TextField(
                localizedString("labs.add.referenceLow"), fields.lowerBound, { fields = fields.copy(lowerBound = it) }, Modifier.testTag("biomarker.editor.lowerBound"), keyboardOptions = decimal,
            )
        }
        HLFormField(localizedString("labs.add.referenceHigh")) {
            TextField(
                localizedString("labs.add.referenceHigh"), fields.upperBound, { fields = fields.copy(upperBound = it) }, Modifier.testTag("biomarker.editor.upperBound"), keyboardOptions = decimal,
            )
        }
    }
    Section(header = { HLSectionHeader(localizedString("biomarker.editor.context")) }) {
        TextField(
            localizedString("biomarker.editor.contextField"), fields.context, { fields = fields.copy(context = it) }, Modifier.testTag("biomarker.editor.context"),
            growsVertically = true, minLines = 2, maxLines = 5,
        )
    }
    if (isEditing) {
        Section(footer = { Text(localizedString("biomarker.editor.hidden.footer")) }) {
            Toggle(fields.hidden, { fields = fields.copy(hidden = it) }, Modifier.testTag("biomarker.editor.hidden")) { HLRowTitle(localizedString("biomarker.editor.hidden")) }
        }
    }
    inlineError?.let { Section { HLFormErrorText(it) } }
    HlFocusOnSettle(focus)
}

/** The suggestions with their panels. Forty-eight of them are a page of the sheet on Android, where a menu has no room for them. */
@Composable
private fun BiomarkerEditorState.SeedSection() = Section(
    header = { HLSectionHeader(localizedString("biomarker.editor.seed.section")) },
    footer = {
        Text(localizedString("biomarker.editor.seed.footer"))
        HLSourcesLink(MedicalSourceTopic.LabReferenceRanges)
    },
) {
    val stack = LocalHlSheetStack.current
    val title = localizedString("biomarker.editor.seed.label")
    val chosen = selectedSeedSlug?.let(BiomarkerSeedCatalog::seed)?.displayName ?: localizedString("biomarker.editor.seed.none")
    HLSettingsActionRow(title, HLSettingsActionRow.Presents.push, Modifier.testTag("biomarker.editor.seed"), trailing = { HLSettingsRowValueText(chosen) }) {
        stack?.push(title) {
            SeedChoices(selectedSeedSlug) {
                choose(it)
                stack.pop()
            }
        }
    }
}

@Composable
private fun SeedChoices(selected: String?, choose: (BiomarkerSeed?) -> Unit) = HLForm {
    Section { HLChoiceRow(localizedString("biomarker.editor.seed.none"), isSelected = selected == null) { choose(null) } }
    for (panel in BiomarkerSeedPanel.entries) {
        Section(header = { HLSectionHeader(panel.displayName) }) {
            for (seed in BiomarkerSeedCatalog.seeds(`in` = panel)) {
                HLChoiceRow(seed.displayName, modifier = Modifier.testTag("biomarker.editor.seed.${seed.slug}"), isSelected = seed.slug == selected) { choose(seed) }
            }
        }
    }
}

// inlined: focusedField, Field: HlFocusOnSettle, and the key "next" of the keyboard
// inlined: applySeed: choose
// inlined: LabFormField: HLFormField
// inlined: HLSpace.xs 0 of 1: HLFormField has the gap
