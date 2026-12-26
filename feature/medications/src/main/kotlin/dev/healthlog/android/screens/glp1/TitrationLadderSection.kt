package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.screens.shared.FormSaveGate
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

object TitrationLadderSection {
    fun formatDose(mg: Double): String =
        HLValueFormat.string(mg, unit = HLUnit.Milligrams, fractionDigits = 0..RecordedNumber.precision(mg).fractionDigits)

    /** In the unit it was entered in, where that is neither milligrams nor micrograms. */
    fun formatDose(entry: TitrationLadderEntry): String = entry.otherUnit?.let { "${RecordedNumber.text(entry.dose)}\u00A0$it" } ?: formatDose(entry.dose)
}

/** The steps of the dose: the schedule of the label beside those that were recorded, and the row that adds one. */
@Composable
fun TitrationLadderSection(store: TitrationLadderStore, onAdd: () -> Unit) {
    var editorEntry: TitrationLadderEntry? by remember { mutableStateOf(null) }
    HlDeleteConfirmation {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("glp1.titration.section.label"), rank = HLSectionRank.area)
            val drug = store.catalogDrug
            val catalogSteps = store.catalogTimelineSteps
            if (drug != null && catalogSteps.isNotEmpty()) HLCard { TitrationCatalogTimelineView(catalogSteps, drug.id) }
            val title = localizedString("Delete entry?")
            val message = localizedString("The history entry will be removed. This action cannot be undone.")
            HLCard(layout = HLCardLayout.rows) {
                for (entry in store.mergedTimeline) key(entry.id) {
                    val isEditable = entry.source == TitrationLadderEntry.Source.local || store.canEditServerSteps
                    Glp1RowActions(
                        edit = if (isEditable) ({ editorEntry = entry }) else null,
                        delete = if (isEditable) HLDeleteAction.confirmed(title, message) { store.delete(entry.id) } else null,
                    ) {
                        HLHistoryRow(HLDateFormat.date(entry.effectiveFrom), TitrationLadderSection.formatDose(entry), detail = HLRowDetail.text(entry.note?.replace('\n', ' ')))
                    }
                }
                HLSettingsActionRow(localizedString("Add titration step"), HLSettingsActionRow.Presents.create, Modifier.testTag("glp1.titration.add"), action = onAdd)
            }
        }
    }
    Sheet(editorEntry, { editorEntry = null }) { entry ->
        TitrationStepEditSheet(entry) { effective, dose, note -> store.update(entry.id, effective, dose, note) }
    }
}

/** The `@State` of the sheet. */
private class TitrationStepEditState(entry: TitrationLadderEntry?) {
    private val initialEffectiveFrom = entry?.effectiveFrom ?: HLClock.now()
    private val initialDoseString = entry?.let { RecordedNumber.entryText(it.dose) }.orEmpty()
    private val initialNote = entry?.note.orEmpty()
    var effectiveFrom: Instant by mutableStateOf(initialEffectiveFrom)
    var doseString by mutableStateOf(initialDoseString)
    var note by mutableStateOf(initialNote)
    val gate = FormSaveGate()

    val isDirty: Boolean
        get() = !Calendar(HLClock.zone()).isDate(effectiveFrom, inSameDayAs = initialEffectiveFrom) || doseString != initialDoseString || note != initialNote
    val parsedDose: Double?
        get() = LocaleDecimalParser.parse(doseString)?.takeIf { it > 0 }
}

/** One step: from when, how much, and a note. Without an [entry] a new one. */
@Composable
fun TitrationStepEditSheet(entry: TitrationLadderEntry?, onSave: suspend (Instant, Double, String?) -> HLError?) {
    val state = remember { TitrationStepEditState(entry) }
    val save: suspend () -> Boolean = {
        val dose = state.parsedDose
        dose != null && state.gate.submit { onSave(state.effectiveFrom, dose, state.note.trimmingWhitespacesAndNewlines().ifEmpty { null }) }
    }
    HLSheetScaffold(
        localizedString(if (entry == null) "Titration step" else "Edit step"),
        action = if (entry == null) HLSheetAction.add(isEnabled = state.parsedDose != null, save) else HLSheetAction.save(isEnabled = state.parsedDose != null, save),
        isDirty = state.isDirty,
        confirmIdentifier = "glp1.sheet.save",
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("Effective from")) }) {
                DatePicker(state.effectiveFrom, { state.effectiveFrom = it }, displayedComponents = setOf(DatePickerComponent.date)) {
                    HLRowTitle(localizedString("glp1.titration.date.label"))
                }
            }
            val unit = entry?.otherUnit
            Section(header = { HLSectionHeader(if (unit != null) localizedString("glp1.titration.dose.header %@", unit) else localizedString("Dose (mg)")) }) {
                TextField(
                    localizedString("glp1.titration.dose.placeholder"), state.doseString, { state.doseString = it }, Modifier.fillMaxWidth().testTag("glp1.titration.dose"),
                    font = Font.hlBody.monospacedDigit(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            Section(header = { HLSectionHeader(localizedString("Note")) }) {
                TextField(localizedString("Optional"), state.note, { state.note = it }, Modifier.fillMaxWidth(), growsVertically = true, minLines = 3, maxLines = 6)
            }
            state.gate.error?.let { Section { HLFormErrorText(it.userFacingDescription) } }
        }
    }
}

// inlined: TitrationRow, timeline, Mode, titleKey: stand in the composables
// inlined: showsAddRowOnly: GLP1DetailStack lays the rows of the empty journals out itself
// inlined: mode: a step that is there, or null for a new one
