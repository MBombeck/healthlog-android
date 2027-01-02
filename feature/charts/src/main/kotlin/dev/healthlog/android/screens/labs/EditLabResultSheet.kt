package dev.healthlog.android.screens.labs

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.fromEditor
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The `@State` of the form. */
internal class EditLabResultState(private val store: LabsStore, opened: LabResultDTO) {
    /** As it was opened, until its marker turns out to have another unit. */
    var result by mutableStateOf(opened)
        private set

    /** Its marker, where the number says no unit and the server takes one. */
    val markerLackingUnit: BiomarkerDTO?
        get() = store.biomarkers.firstOrNull { it.id == result.biomarkerId }?.takeIf { sendsUnit && store.referenceUnit(result).isMissing(result) }

    /** What the person says the number is in, where it said nothing. */
    var statedUnit by mutableStateOf("")
    private val sendsUnit: Boolean get() = isLinked && ServerFeatureKeys.isOpen(ServerFeatureKey.labMarkerUnitChange)

    /** Given by the reading: the server refuses to turn a number into words or back. */
    val resultType: LabResultType = if (result.isQualitative) LabResultType.qualitative else LabResultType.numeric
    val isLinked: Boolean get() = result.isLinked
    val offersNoUnit: Boolean = LabUnit.offersNoUnit(current = result.unit)

    // The stored panel can be a key ("coagulation"); the field shows its name.
    private val initialFree = LabFreeText(
        result.analyte, if (LabUnit.isUnity(result.unit)) "" else result.unit, LabUnit.isUnity(result.unit), LabPanelName.display(result.panel).orEmpty(),
        RecordedNumber.entryText(result.referenceLow), RecordedNumber.entryText(result.referenceHigh),
    )
    var free by mutableStateOf(initialFree)
    private val initialValueText = RecordedNumber.entryText(result.value)
    var valueText by mutableStateOf(initialValueText)
    var qualitativeText by mutableStateOf(result.valueText.orEmpty())

    /** The zone of the account when the form opened. */
    val timeZone: ZoneId = ProfileDay.timeZone
    private val initialTakenAt: Instant = LabsDateFormat.readingDate(result.takenAt, ProfileDay.calendar(timeZone)) ?: HLClock.now()
    val storedTakenAt: Instant get() = initialTakenAt
    var takenAt: Instant by mutableStateOf(initialTakenAt)

    /** A reading that already lies in the future keeps its time. */
    val backdateBound: Instant = maxOf(HLClock.now(), initialTakenAt)

    /** The note comes with the reading itself, the list only says that there is one. */
    private var initialNote by mutableStateOf("")
    var note by mutableStateOf("")
    var loadedNote by mutableStateOf(false)
        private set
    var noteLoadFailed by mutableStateOf(false)
        private set
    var saveError: String? by mutableStateOf(null)
        private set

    val canSave: Boolean
        get() {
            val hasResult = if (resultType == LabResultType.numeric) LocaleDecimalParser.parse(valueText) != null else qualitativeText.isNotBlank()
            return hasResult && (isLinked || free.analyte.isNotBlank())
        }

    val isDirty: Boolean
        get() = valueText != initialValueText || qualitativeText != result.valueText.orEmpty() || takenAt != initialTakenAt || note != initialNote ||
            statedUnit.isNotBlank() ||
            !isLinked && free.copy(unit = "", noUnit = false) != initialFree.copy(unit = "", noUnit = false) ||
            !isLinked && LabUnit.wire(typed = free.unit, noUnit = free.noUnit).orEmpty() != result.unit

    suspend fun loadNote() {
        if (loadedNote && !noteLoadFailed) return
        if (result.hasNote) {
            val detail = tryOrNull { store.fetchDetail(result.id) }
            if (detail != null) {
                // Read again over a note typed meanwhile: the typed one stays, only what it is compared with moves.
                if (note == initialNote) note = detail.note.orEmpty()
                initialNote = detail.note.orEmpty()
            }
            noteLoadFailed = detail == null
        }
        loadedNote = true
    }

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        if (!canSave) return false
        saveError = null
        val number = if (resultType == LabResultType.numeric) EditLabResultSheet.valueToSend(valueText, initialValueText) else null
        val patch = LabResultPatch(
            value = number,
            valueText = if (resultType == LabResultType.qualitative) qualitativeText.trim() else null,
            // Untouched, a reading with a date only keeps it and does not become noon of this place.
            takenAt = if (takenAt == initialTakenAt) result.takenAt else iso8601(takenAt),
            note = EditLabResultSheet.noteToSend(note, isRead = loadedNote && !noteLoadFailed),
            unit = when {
                !sendsUnit -> null
                markerLackingUnit != null -> LabUnit.wire(typed = statedUnit, noUnit = false)
                // The unit that stood beside the number, so it is not taken for one in another.
                number != null -> result.unit.ifBlank { null }
                else -> null
            },
        ).let { if (isLinked) it else it.withFreeText() }
        if (store.updateLab(result.id, patch)) return true
        saveError = store.lastError ?: localized("labs.save.failed")
        store.labs.firstOrNull { it.id == result.id }?.let { result = result.copy(unit = it.unit, unitMissing = it.unitMissing, referenceLow = it.referenceLow, referenceHigh = it.referenceHigh) }
        return false
    }

    /** An emptied field clears what is stored; a bound that cannot be read leaves it alone. */
    private fun LabResultPatch.withFreeText() = copy(
        analyte = free.analyte.trim().ifEmpty { null },
        unit = LabUnit.wire(typed = free.unit, noUnit = free.noUnit),
        panel = RecordPatchField.fromEditor(LabPanelName.toSave(typed = free.panel, stored = result.panel)),
        referenceLow = RecordPatchField.fromEditor(free.referenceLow) { LocaleDecimalParser.parse(it) },
        referenceHigh = RecordPatchField.fromEditor(free.referenceHigh) { LocaleDecimalParser.parse(it) },
    )
}

object EditLabResultSheet {
    /** Until the stored note was read an empty field means nothing, and only something typed goes out. */
    fun noteToSend(typed: String, isRead: Boolean): RecordPatchField<String> {
        val trimmed = typed.trim()
        return when {
            isRead -> RecordPatchField.fromEditor(trimmed)
            trimmed.isEmpty() -> RecordPatchField.Unchanged
            else -> RecordPatchField.Set(trimmed)
        }
    }

    /** Null while nobody touched the field: a new note or date never writes the number again. */
    fun valueToSend(valueText: String, initialValueText: String, locale: Locale = Locale.getDefault()): Double? =
        if (valueText == initialValueText) null else LocaleDecimalParser.parse(valueText, locale)
}

/** Corrects a reading. One of a marker takes name, unit and range from the catalogue and only shows them. */
@Composable
fun EditLabResultSheet(store: LabsStore, result: LabResultDTO) {
    val state = remember(result.id) { EditLabResultState(store, result) }
    LaunchedEffect(state) { state.loadNote() }
    HLSheetScaffold(localizedString("labs.edit.title"), action = HLSheetAction.save(state.canSave) { state.save() }, isDirty = state.isDirty) { state.Content() }
}

@Composable
private fun EditLabResultState.Content() = HLForm {
    val analyte = remember { FocusRequester() }
    val value = remember { FocusRequester() }
    if (isLinked) {
        Section(header = { HLSectionHeader(localizedString("labs.edit.linked.section")) }) {
            LabFact(localizedString("labs.add.analyte"), result.analyte)
            val marker = markerLackingUnit
            if (marker == null) LabFact(localizedString("labs.add.unit"), LabUnit.standalone(result.unit).orEmpty()) else {
                HLFormField(localizedString("labs.add.unit")) {
                    TextField(
                        LabUnit.display(marker.unit), statedUnit, { statedUnit = it }, Modifier.testTag("labs.edit.statedUnit"),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
                    )
                }
                LabMarkerUnitChoice(marker, statedUnit) { statedUnit = it }
            }
            result.referenceLow?.let { LabFact(localizedString("labs.add.referenceLow"), RecordedNumber.limitText(it)) }
            result.referenceHigh?.let { LabFact(localizedString("labs.add.referenceHigh"), RecordedNumber.limitText(it)) }
        }
    } else {
        LabFreeTextSection(free, { free = it }, offersNoUnit, enabled = true, analyte)
    }
    Section(header = { HLSectionHeader(localizedString("labs.add.value.section")) }) {
        if (resultType == LabResultType.numeric) {
            LabNumberField(valueText, { valueText = it }, LabUnit.suffix(statedUnit.ifBlank { result.unit }), enabled = true, value)
        } else {
            LabWordsField(qualitativeText, { qualitativeText = it }, enabled = true, value)
        }
        DatePicker(takenAt, { takenAt = it }, Modifier.testTag("labs.add.takenAt"), latest = backdateBound, zone = timeZone, stored = storedTakenAt) {
            HLRowTitle(localizedString("labs.add.takenAt"))
        }
    }
    Section(header = { HLSectionHeader(localizedString("labs.add.note.section")) }) {
        // Open once the stored note is here, so its answer never takes the place of something typed.
        TextField(
            localizedString("labs.add.note"), note, { note = it }, Modifier.testTag("labs.add.note"), growsVertically = true, minLines = 2, maxLines = 4, enabled = loadedNote,
        )
        if (noteLoadFailed) HLBlockFailure(message = localizedString("labs.edit.note.loadFailed"), retryIdentifier = "labs.edit.note.retry") { loadNote() }
    }
    saveError?.let { Section { HLFormErrorText(it) } }
    HlFocusOnSettle(if (isLinked) value else analyte)
}

// inlined: linkedReadOnlySection, freeTextSection, valueSection, noteSection: Content, with the fields of AddLabResultSheet
// inlined: focusedField, Field: HlFocusOnSettle, and the key "next" of the keyboard
// inlined: LabFormField, LabNoUnitToggle, LabQualitativeSuggestionChips, labs_add_freetext_section, labs_unit_placeholder, biomarker_editor_panel, labs_add_panel, labs_add_value, labs_form_qualitativeplaceholder, labs.form.qualitative.field: the sections of AddLabResultSheet, which both forms show
