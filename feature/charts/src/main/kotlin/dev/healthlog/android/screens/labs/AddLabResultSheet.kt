package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.models.labs.selectable
import dev.healthlog.android.screens.visits.ReadVisitSuggestions
import dev.healthlog.android.screens.visits.VisitSuggestionPicker
import dev.healthlog.android.screens.visits.VisitSuggestionsReader
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId

/** The `@State` of the form. */
internal class AddLabResultState(private val store: LabsStore, askVisits: suspend (Instant) -> VisitSuggestions) {
    val markers: List<BiomarkerDTO> get() = store.biomarkers

    /** No blood is drawn in the future. */
    val backdateBound: Instant = HLClock.now()

    /** The zone of the account when the form opened. */
    val timeZone: ZoneId = ProfileDay.timeZone
    private val initial = LabEntryDraft(takenAt = backdateBound)
    var draft by mutableStateOf(initial)

    /** Offered from the server on that knows it. */
    val offersNoUnit: Boolean = LabUnit.offersNoUnit()
    val visits = VisitSuggestionsReader(askVisits)
    var isSaving by mutableStateOf(false)
        private set
    var saveError: String? by mutableStateOf(null)
        private set

    /** The marker a refusal asks to give a unit first. Its editor is offered under the sentence. */
    var markerNeedingUnit: BiomarkerDTO? by mutableStateOf(null)
        private set

    /** How many "save and next" kept: without it the sheet looks the same after a value as before it. */
    var savedCount by mutableIntStateOf(0)
        private set

    val linkedMarker: BiomarkerDTO? get() = draft.selectedBiomarkerID?.let { id -> store.biomarkers.firstOrNull { it.id == id } }
    val isLinked: Boolean get() = linkedMarker != null
    private val parsedValue: Double? get() = LocaleDecimalParser.parse(draft.valueText)
    private val hasResult: Boolean get() = if (draft.resultType == LabResultType.numeric) parsedValue != null else draft.qualitativeText.isNotBlank()

    /** The name of a linked value is the marker's, a free one needs its own. */
    val canSave: Boolean get() = !isSaving && hasResult && (isLinked || draft.analyte.isNotBlank())

    /** The kind and the time alone are nothing to lose. */
    val isDirty: Boolean
        get() = draft.copy(
            takenAt = initial.takenAt, resultType = initial.resultType, printedUnit = "", unit = draft.unit.trim(), analyte = draft.analyte.trim(),
            panel = draft.panel.trim(), note = draft.note.trim(), qualitativeText = draft.qualitativeText.trim(),
        ) != initial

    /** Beside the value: the printed unit of a linked reading, else the marker's or the typed one. */
    val valueUnitSuffix: String?
        get() {
            val marker = linkedMarker ?: return LabUnit.suffix(LabUnit.wire(typed = draft.unit, noUnit = draft.noUnit))
            if (LabUnit.isUnity(marker.unit)) return null
            return LabUnit.suffix(LabPrintedUnit.sent(draft.printedUnit, markerUnit = marker.unit)) ?: LabUnit.suffix(marker.unit)
        }

    fun choose(biomarkerID: String?) {
        // The printed unit belonged to the other marker.
        draft = draft.copy(selectedBiomarkerID = biomarkerID, printedUnit = if (biomarkerID == draft.selectedBiomarkerID) draft.printedUnit else "")
    }

    /** A number or words, never both and never a zero nobody typed. */
    private fun body(): LabResultCreate {
        val number = parsedValue.takeIf { draft.resultType == LabResultType.numeric }
        val words = draft.qualitativeText.trim().takeIf { draft.resultType == LabResultType.qualitative }
        val takenAt = iso8601(draft.takenAt)
        val note = draft.note.trim().ifEmpty { null }
        val marker = linkedMarker
        return if (marker != null) {
            LabResultCreate(
                biomarkerId = marker.id, value = number,
                valueText = words?.let { if (LabUnit.isUnity(marker.unit)) it else LabPrintedUnit.sentText(it, printed = draft.printedUnit, markerUnit = marker.unit) },
                unit = if (number == null) null else LabPrintedUnit.stated(draft.printedUnit, markerUnit = marker.unit),
                takenAt = takenAt, note = note, encounterId = visits.selection,
            )
        } else {
            LabResultCreate(
                panel = draft.panel.trim().ifEmpty { null }, analyte = draft.analyte.trim(), value = number, valueText = words,
                unit = LabUnit.wire(typed = draft.unit, noUnit = draft.noUnit),
                referenceLow = LocaleDecimalParser.parse(draft.referenceLowText), referenceHigh = LocaleDecimalParser.parse(draft.referenceHighText),
                takenAt = takenAt, note = note, encounterId = visits.selection,
            )
        }
    }

    /** True closes the sheet. With [keepOpen] it stays, for the next value of the report. */
    suspend fun save(keepOpen: Boolean = false): Boolean {
        if (!canSave) return false
        isSaving = true
        saveError = null
        try {
            if (!store.createLab(body())) {
                saveError = store.lastError ?: localized("labs.save.failed")
                markerNeedingUnit = if (store.lastErrorWasMarkerUnitUnset) {
                    LabsRefusal.markerNeedingUnit(linkedId = draft.selectedBiomarkerID, analyte = draft.analyte, `in` = store.biomarkers)
                } else {
                    null
                }
                return false
            }
            markerNeedingUnit = null
            if (!keepOpen) return true
            savedCount += 1
            draft = draft.resetForNextValue()
            return false
        } finally {
            isSaving = false
        }
    }

    /** The marker has its unit now: the refusal no longer stands, and the next save can land. */
    fun clearResolvedUnitRefusal() {
        val current = store.biomarkers.firstOrNull { it.id == markerNeedingUnit?.id } ?: return
        if (LabUnit.isNoUnit(current.unit)) return
        saveError = null
        markerNeedingUnit = null
    }
}

/**
 * A new laboratory value: for a marker of the catalogue, which brings name, unit
 * and range, or with a name of its own.
 */
@Composable
fun AddLabResultSheet(store: LabsStore, visitSuggestions: suspend (Instant) -> VisitSuggestions) {
    val state = remember(store) { AddLabResultState(store, visitSuggestions) }
    var editingMarker: BiomarkerDTO? by remember { mutableStateOf(null) }
    ReadVisitSuggestions(state.visits, day = state.draft.takenAt)
    HLSheetScaffold(localizedString("labs.add.sheetTitle"), action = HLSheetAction.add(state.canSave) { state.save() }, isDirty = state.isDirty) {
        state.Content(setMarkerUnit = { editingMarker = it })
    }
    Sheet(
        editingMarker,
        onDismiss = {
            editingMarker = null
            state.clearResolvedUnitRefusal()
        },
    ) { BiomarkerEditorSheet(store, existing = it) }
}

@Composable
private fun AddLabResultState.Content(setMarkerUnit: (BiomarkerDTO) -> Unit) {
    val analyte = remember { FocusRequester() }
    val value = remember { FocusRequester() }
    // The next value of the report begins at the top again.
    LaunchedEffect(savedCount) { if (savedCount > 0) runCatching { analyte.requestFocus() } }
    HLForm {
        // Closed while a save runs: "save and next" empties the fields and would take along what was typed meanwhile.
        val open = !isSaving
        BiomarkerSection(open)
        if (!isLinked) FreeTextSection(open, analyte)
        ValueSection(open, value)
        Section(header = { HLSectionHeader(localizedString("labs.add.note.section")) }) {
            TextField(
                localizedString("labs.add.note"), draft.note, { draft = draft.copy(note = it) }, Modifier.testTag("labs.add.note"),
                growsVertically = true, minLines = 2, maxLines = 4, enabled = open,
            )
        }
        // What the button keeps is its own second line. The footer only counts.
        Section(footer = if (savedCount > 0) { { Text(localizedString("labs.add.saveAndNext.saved %lld", savedCount)) } } else null) {
            HLSettingsActionRow(
                localizedString("labs.add.saveAndNext"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("labs.add.saveAndNext"),
                icon = "plus", subtitle = localizedString("labs.add.saveAndNext.footer"), enabled = canSave,
            ) { Task { save(keepOpen = true) } }
        }
        saveError?.let { sentence ->
            Section {
                HLFormErrorText(sentence)
                markerNeedingUnit?.let { marker ->
                    HLSettingsActionRow(localizedString("labs.add.setMarkerUnit"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("labs.add.setMarkerUnit"), icon = "ruler") {
                        setMarkerUnit(marker)
                    }
                }
            }
        }
    }
    HlFocusOnSettle(if (isLinked) value else analyte)
}

@Composable
private fun AddLabResultState.BiomarkerSection(open: Boolean) = Section(header = { HLSectionHeader(localizedString("labs.add.biomarker.section")) }) {
    // A hidden marker takes no new values.
    val selectable = markers.selectable
    HLFormPicker(
        localizedString("labs.add.biomarker.label"), draft.selectedBiomarkerID, ::choose, listOf(null) + selectable.map { it.id }, Modifier.testTag("labs.add.biomarker"), enabled = open,
    ) { id -> selectable.firstOrNull { it.id == id }?.name ?: localizedString("labs.add.biomarker.none") }
    val marker = linkedMarker ?: return@Section
    LabFact(localizedString("labs.add.unit"), LabUnit.standalone(marker.unit).orEmpty())
    // Without a unit nothing is converted, so there is no printed one to ask for.
    if (!LabUnit.isUnity(marker.unit)) {
        TextField(
            localizedString("labs.add.printedUnit"), draft.printedUnit, { draft = draft.copy(printedUnit = it) }, Modifier.testTag("labs.add.printedUnit"), enabled = open,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
        )
        LabMarkerUnitChoice(marker, draft.printedUnit) { draft = draft.copy(printedUnit = it) }
    }
    marker.lowerBound?.let { LabFact(localizedString("labs.add.referenceLow"), RecordedNumber.limitText(it)) }
    marker.upperBound?.let { LabFact(localizedString("labs.add.referenceHigh"), RecordedNumber.limitText(it)) }
}

/** What the marker brings, shown and not asked. */
@Composable
internal fun LabFact(label: String, value: String) = LabeledContent(label = { HLRowTitle(label) }) { Text(value, foregroundStyle = HLText.secondary) }

@Composable
private fun AddLabResultState.FreeTextSection(open: Boolean, focus: FocusRequester) = LabFreeTextSection(
    LabFreeText(draft.analyte, draft.unit, draft.noUnit, draft.panel, draft.referenceLowText, draft.referenceHighText),
    { draft = draft.copy(analyte = it.analyte, unit = it.unit, noUnit = it.noUnit, panel = it.panel, referenceLowText = it.referenceLow, referenceHighText = it.referenceHigh) },
    offersNoUnit, open, focus,
)

/** The fields of a value without a marker, the same on both forms. */
internal data class LabFreeText(val analyte: String, val unit: String, val noUnit: Boolean, val panel: String, val referenceLow: String, val referenceHigh: String)

/** The name stands over each field, so that a filled one still says what it holds. */
@Composable
internal fun LabFreeTextSection(text: LabFreeText, onChange: (LabFreeText) -> Unit, offersNoUnit: Boolean, enabled: Boolean, focus: FocusRequester) =
    Section(header = { HLSectionHeader(localizedString("labs.add.freeText.section")) }) {
        val next = KeyboardOptions(imeAction = ImeAction.Next)
        val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
        HLFormField(localizedString("labs.add.analyte")) {
            TextField(
                localizedString("labs.add.analyte"), text.analyte, { onChange(text.copy(analyte = it)) }, Modifier.focusRequester(focus).testTag("labs.add.analyte"),
                enabled = enabled, keyboardOptions = next,
            )
        }
        if (!text.noUnit) {
            HLFormField(localizedString("labs.add.unit")) {
                TextField(
                    localizedString("labs.unit.placeholder"), text.unit, { onChange(text.copy(unit = it)) }, Modifier.testTag("labs.add.unit"), enabled = enabled,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
                )
            }
        }
        if (offersNoUnit) LabNoUnitToggle(text.noUnit, enabled) { onChange(text.copy(noUnit = it)) }
        HLFormField(localizedString("biomarker.editor.panel")) {
            TextField(localizedString("labs.add.panel"), text.panel, { onChange(text.copy(panel = it)) }, Modifier.testTag("labs.add.panel"), enabled = enabled, keyboardOptions = next)
        }
        HLFormField(localizedString("labs.add.referenceLow")) {
            TextField(
                localizedString("labs.add.referenceLow"), text.referenceLow, { onChange(text.copy(referenceLow = it)) }, Modifier.testTag("labs.add.referenceLow"),
                enabled = enabled, keyboardOptions = decimal,
            )
        }
        HLFormField(localizedString("labs.add.referenceHigh")) {
            TextField(
                localizedString("labs.add.referenceHigh"), text.referenceHigh, { onChange(text.copy(referenceHigh = it)) }, Modifier.testTag("labs.add.referenceHigh"),
                enabled = enabled, keyboardOptions = decimal,
            )
        }
    }

@Composable
private fun AddLabResultState.ValueSection(open: Boolean, focus: FocusRequester) = Section(header = { HLSectionHeader(localizedString("labs.add.value.section")) }) {
    LabResultTypePicker(draft.resultType) { if (open) draft = draft.copy(resultType = it) }
    if (draft.resultType == LabResultType.numeric) {
        LabNumberField(draft.valueText, { draft = draft.copy(valueText = it) }, valueUnitSuffix, open, focus)
    } else {
        LabWordsField(draft.qualitativeText, { draft = draft.copy(qualitativeText = it) }, open, focus)
    }
    DatePicker(
        draft.takenAt, { draft = draft.copy(takenAt = it) }, Modifier.testTag("labs.add.takenAt"), latest = backdateBound, zone = timeZone, enabled = open,
    ) { HLRowTitle(localizedString("labs.add.takenAt")) }
    if (visits.suggestions.candidates.isNotEmpty()) VisitSuggestionPicker(visits.suggestions.candidates, visits.selection) { visits.selection = it }
}

@Composable
internal fun LabNumberField(text: String, onChange: (String) -> Unit, unit: String?, enabled: Boolean, focus: FocusRequester) =
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            localizedString("labs.add.value"), text, onChange, Modifier.weight(1f).focusRequester(focus).testTag("labs.add.value"), enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
        if (unit != null) Text(unit, foregroundStyle = HLText.secondary)
    }

@Composable
internal fun LabWordsField(text: String, onChange: (String) -> Unit, enabled: Boolean, focus: FocusRequester) {
    TextField(
        localizedString("labs.form.qualitativePlaceholder"), text, onChange, Modifier.focusRequester(focus).testTag("labs.form.qualitative.field"), enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
    LabQualitativeSuggestionChips(text) { if (enabled) onChange(it) }
}

// inlined: biomarkerSection, freeTextSection, valueSection, noteSection, saveAndNextSection: BiomarkerSection, FreeTextSection, ValueSection and Content
// inlined: selectedBiomarkerID, analyte, unit, printedUnit, panel, note, currentDraft, resetForNextValue: LabEntryDraft, the one state of the fields
// inlined: focusedField, Field: HlFocusOnSettle, and the key "next" of the keyboard
// inlined: LabFormField: HLFormField
