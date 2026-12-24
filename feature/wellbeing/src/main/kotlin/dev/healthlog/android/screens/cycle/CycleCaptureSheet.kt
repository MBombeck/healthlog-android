package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.Alert
import dev.healthlog.android.designsystem.AlertButton
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLNumberEntry
import dev.healthlog.android.designsystem.HLNumberField
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlDiscardQuestion
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.cycle.CycleCervicalMucus
import dev.healthlog.android.models.cycle.CycleCervixFirmness
import dev.healthlog.android.models.cycle.CycleCervixOpening
import dev.healthlog.android.models.cycle.CycleCervixPosition
import dev.healthlog.android.models.cycle.CycleContraceptiveKind
import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import dev.healthlog.android.models.cycle.CycleDayLogDTO
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CycleFlowReconciliation
import dev.healthlog.android.models.cycle.CycleOvulationTest
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CycleSymptomDTO
import dev.healthlog.android.models.cycle.CycleTestResult
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.transform
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

internal object CycleCaptureSheet {
    const val noteLimit = 500

    /** The most symptoms of one's own the server keeps. */
    const val customSymptomLimit = 50
}

/** The `@State` of the sheet: everything about one day. */
internal class CycleCaptureSheetState(val store: CycleStore, initialDate: Instant?) {
    var date: Instant by mutableStateOf(initialDate ?: HLClock.now())
        private set

    /** Another day was chosen while this one holds unsaved input. iOS 1.7 empties the form without a word. */
    var askedDate: Instant? by mutableStateOf(null)

    /** A period that begins or ends; it is sent with the day. */
    var periodAction: CyclePeriodAction? by mutableStateOf(null)
    var flow by mutableStateOf(CycleFlowLevel.none)
    var selectedSymptoms: Set<String> by mutableStateOf(emptySet())
    var symptomSeverity: Map<String, Int> by mutableStateOf(emptyMap())
    private var existingID: String? = null

    /** Only a day that was read may be saved: the form is the whole day. */
    val dayLoad = DayLogPrefill()
    var hasBBT by mutableStateOf(false)

    /** In degrees Celsius, whatever the account shows. */
    var bbt by mutableDoubleStateOf(36.5)
    var bbtEntry: HLNumberEntry.State by mutableStateOf(HLNumberEntry.State.Empty)
    var temperatureExcluded by mutableStateOf(false)
    var ovulationTest: CycleOvulationTest? by mutableStateOf(null)
    var cervicalMucus: CycleCervicalMucus? by mutableStateOf(null)
    var cervixPosition: CycleCervixPosition? by mutableStateOf(null)
    var cervixFirmness: CycleCervixFirmness? by mutableStateOf(null)
    var cervixOpening: CycleCervixOpening? by mutableStateOf(null)
    var sexualActivity by mutableStateOf(false)
    var protectedSex by mutableStateOf(false)
    var intermenstrualBleeding by mutableStateOf(false)
    var pregnancyTest: CycleTestResult? by mutableStateOf(null)
    var progesteroneTest: CycleTestResult? by mutableStateOf(null)
    var contraceptive: CycleContraceptiveKind? by mutableStateOf(null)
    var note by mutableStateOf("")
    var isSaving by mutableStateOf(false)
    var error: String? by mutableStateOf(null)

    /** Bleeding was noted without a word about a period. */
    var showPeriodStartPrompt by mutableStateOf(false)
    var saveTick by mutableIntStateOf(0)
    var saveErrorTick by mutableIntStateOf(0)
    private var baseline: List<Any?>? by mutableStateOf(null)

    val canSave: Boolean get() = dayLoad.canSave && !isSaving && (!hasBBT || bbtEntry.value != null)

    private val formFingerprint: List<Any?>
        get() = listOf(
            periodAction, flow, selectedSymptoms, symptomSeverity, hasBBT, bbt, temperatureExcluded,
            ovulationTest, cervicalMucus, cervixPosition, cervixFirmness, cervixOpening, sexualActivity,
            protectedSex, intermenstrualBleeding, pregnancyTest, progesteroneTest, contraceptive, note,
        )
    val isDirty: Boolean get() = baseline.let { it != null && it != formFingerprint }

    fun toggle(symptom: String, isOn: Boolean) {
        selectedSymptoms = if (isOn) selectedSymptoms + symptom else selectedSymptoms - symptom
        if (!isOn) symptomSeverity = symptomSeverity - symptom
    }

    fun rate(symptom: String, severity: Int) {
        symptomSeverity = if (severity == 0) symptomSeverity - symptom else symptomSeverity + (symptom to severity)
    }

    /** What is typed belongs to a day. Before the form shows another one it asks. */
    fun onDate(newValue: Instant) {
        if (isDirty && CycleCaptureSheet.dayKey(newValue) != CycleCaptureSheet.dayKey(date)) askedDate = newValue else show(newValue)
    }

    fun show(newDate: Instant) {
        date = newDate
    }

    suspend fun loadDay() {
        val key = CycleCaptureSheet.dayKey(date)
        val row = when (val outcome = dayLoad.load(key) { store.loadDayLog(date = key) }) {
            // Another day has the form now, or it could not be read: what is there stays.
            DayLogPrefill.Outcome.Superseded, DayLogPrefill.Outcome.Failed -> return
            DayLogPrefill.Outcome.Empty -> null
            is DayLogPrefill.Outcome.Found -> outcome.row
        }
        fill(row)
        baseline = formFingerprint
    }

    /** Null is an empty day. */
    private fun fill(row: CycleDayLogDTO?) {
        existingID = row?.id
        periodAction = null
        flow = row?.flowLevel ?: CycleFlowLevel.none
        intermenstrualBleeding = row?.intermenstrualBleeding ?: false
        selectedSymptoms = row?.symptoms.orEmpty().mapTo(mutableSetOf()) { it.key }
        symptomSeverity = row?.symptoms.orEmpty().mapNotNull { symptom -> symptom.severity?.let { symptom.key to it } }.toMap()
        hasBBT = row?.basalBodyTempC != null
        bbt = row?.basalBodyTempC ?: 36.5
        temperatureExcluded = row?.temperatureExcluded ?: false
        ovulationTest = row?.ovulationTestValue
        cervicalMucus = row?.cervicalMucusValue
        cervixPosition = row?.cervixPositionValue
        cervixFirmness = row?.cervixFirmnessValue
        cervixOpening = row?.cervixOpeningValue
        sexualActivity = row?.sexualActivity ?: false
        protectedSex = row?.protectedSex ?: false
        pregnancyTest = CycleTestResult.entries.fromRawValue(row?.pregnancyTest)
        progesteroneTest = CycleTestResult.entries.fromRawValue(row?.progesteroneTest)
        contraceptive = row?.contraceptiveKind
        note = row?.note.orEmpty()
    }

    /** True closes the sheet. Asks first where the bleeding may be a period that nobody said. */
    suspend fun save(): Boolean {
        if (CycleFlowReconciliation.shouldAskPeriodStarted(flow, periodAction, CycleCaptureSheet.dayKey(date), store.calendar?.days.orEmpty(), store.flowReconciliationDeclined)) {
            showPeriodStartPrompt = true
            return false
        }
        return commit()
    }

    suspend fun commit(): Boolean {
        isSaving = true
        error = null
        val ok = try {
            store.commitCapture(
                dayLog = buildWrite(),
                period = CycleCaptureSheet.buildPeriodRequest(periodAction, date),
                existingID = existingID,
                patch = if (existingID == null) null else buildPatch(),
            )
        } finally {
            isSaving = false
        }
        if (ok) {
            saveTick += 1
            store.clearSaveConfirmation()
        } else {
            error = store.lastError ?: localized("cycle.capture.error.generic")
            saveErrorTick += 1
        }
        return ok
    }

    internal fun buildWrite(): CycleDayLogWrite = CycleCaptureSheet.buildWrite(
        date, flow, selectedSymptoms, symptomSeverity, hasBBT, bbt, temperatureExcluded, ovulationTest, cervicalMucus, cervixPosition, cervixFirmness, cervixOpening,
        intermenstrualBleeding, pregnancyTest, progesteroneTest, contraceptive, sexualActivity, protectedSex, note,
    )

    /** A field that was emptied is cleared, not left out. */
    internal fun buildPatch(): CycleDayLogPatch {
        val trimmedNote = note.trimmingWhitespacesAndNewlines()
        return CycleDayLogPatch(
            flow = RecordPatchField.Set(flow),
            intermenstrualBleeding = intermenstrualBleeding,
            basalBodyTempC = if (hasBBT) RecordPatchField.Set(hundredths(bbt)) else RecordPatchField.Clear,
            temperatureExcluded = hasBBT && temperatureExcluded,
            ovulationTest = patchField(ovulationTest),
            cervicalMucus = patchField(cervicalMucus),
            cervixPosition = patchField(cervixPosition),
            cervixFirmness = patchField(cervixFirmness),
            cervixOpening = patchField(cervixOpening),
            sexualActivity = sexualActivity,
            protectedSex = if (sexualActivity) RecordPatchField.Set(protectedSex) else RecordPatchField.Clear,
            pregnancyTest = patchField(pregnancyTest),
            progesteroneTest = patchField(progesteroneTest),
            contraceptive = patchField(contraceptive),
            symptoms = RecordPatchField.Set(selectedSymptoms.sorted().map { CycleSymptomDTO(key = it, severity = symptomSeverity[it]) }),
            note = if (trimmedNote.isEmpty()) RecordPatchField.Clear else RecordPatchField.Set(trimmedNote),
            loggedAt = CycleCaptureSheet.iso(date),
        )
    }

    private fun <Value> patchField(value: Value?): RecordPatchField<Value> = if (value == null) RecordPatchField.Clear else RecordPatchField.Set(value)
}

/** One day of the cycle: period, flow, symptoms, temperature, and what else a person notes. The caller puts it into a sheet. */
@Composable
fun CycleCaptureSheet(store: CycleStore, units: UnitPreferences, initialDate: Instant? = null) {
    val state = remember { CycleCaptureSheetState(store, initialDate) }
    val dismiss = LocalDismiss.current
    val haptics = LocalHapticFeedback.current
    var customEditor by remember { mutableStateOf<CycleCustomEditorTarget?>(null) }
    OnChange(state.saveTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    OnChange(state.saveErrorTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    LaunchedEffect(CycleCaptureSheet.dayKey(state.date)) {
        state.loadDay()
        store.loadCustomSymptoms()
    }
    HLSheetScaffold(localizedString("cycle.capture.title"), action = HLSheetAction.save(state.canSave) { state.save() }, isDirty = state.isDirty) {
        HLForm {
            CycleCapturePeriodSection(state)
            // Until the day is read there is nothing to change: the answer would write over it.
            Disabled(state.dayLoad.state == DayLogPrefill.State.loading) {
                state.FlowSection()
                state.SymptomsSections()
                state.CustomSymptomsSection { customEditor = it }
                state.FertilitySection(units)
                state.CervixSection()
                state.IntimacySection()
                state.TestsAndContraceptionSection()
                state.NoteSection()
            }
            if (state.dayLoad.state == DayLogPrefill.State.failed) DayLogLoadFailedSection { Task { state.loadDay() } }
            state.error?.let { Section { HLFormErrorText(it) } }
        }
    }
    HlDiscardQuestion(state.askedDate, onDismiss = { state.askedDate = null }, onDiscard = state::show)
    // The answer saves and closes by itself.
    val answer = { Task { if (state.commit()) dismiss() } }
    Alert(
        localizedString("cycle.capture.reconcile.title"),
        state.showPeriodStartPrompt,
        onDismiss = { state.showPeriodStartPrompt = false },
        buttons = listOf(
            AlertButton(localizedString("cycle.capture.reconcile.confirm"), action = {
                state.periodAction = CyclePeriodAction.start
                answer()
            }),
            AlertButton(localizedString("cycle.capture.reconcile.decline"), action = {
                store.declineFlowReconciliation(CycleCaptureSheet.dayKey(state.date))
                answer()
            }),
            AlertButton(HLControlWord.cancel.text, ButtonRole.cancel),
        ),
        message = localizedString("cycle.capture.reconcile.message"),
    )
    Sheet(customEditor, onDismiss = { customEditor = null }) { target ->
        CycleCustomSymptomEditor(target, store) { state.selectedSymptoms += it }
    }
}

// MARK: - Sections

private fun header(key: String): @Composable () -> Unit = { HLSectionHeader(localizedString(key)) }

@Composable
private fun CycleCaptureSheetState.FlowSection() = Section(header = header("cycle.capture.flow.header")) {
    HLAdaptiveSegmentedPicker(localizedString("cycle.capture.flow.header"), CycleFlowLevel.entries, flow, { flow = it }, { localizedString(CycleCaptureSheet.flowLabel(it)) })
}

@Composable
private fun CycleCaptureSheetState.SymptomsSections() {
    for (section in CycleSymptomCatalog.seedSections) {
        key(section.id) {
            Section(header = header(section.titleKey)) { for (item in section.items) key(item.key) { SymptomRow(item.key, localizedString(item.labelKey)) } }
        }
    }
}

/** A switch, and once it is on how strong it was. */
@Composable
private fun CycleCaptureSheetState.SymptomRow(symptom: String, label: String, modifier: Modifier = Modifier) {
    val isOn = symptom in selectedSymptoms
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        Toggle(isOn, { toggle(symptom, it) }) { HLRowTitle(label) }
        if (isOn) {
            HLAdaptiveSegmentedPicker(
                localizedString("cycle.capture.symptoms.severity"), (0..4).toList(), symptomSeverity[symptom] ?: 0, { rate(symptom, it) },
                { if (it == 0) localizedString("cycle.capture.symptoms.severity.none") else "$it" },
            )
        }
    }
}

@Composable
private fun CycleCaptureSheetState.CustomSymptomsSection(edit: (CycleCustomEditorTarget) -> Unit) = Section(header = header("cycle.capture.symptoms.category.custom")) {
    for (symptom in store.customSymptoms) key(symptom.key) { HlDeleteConfirmation { CustomSymptomRow(symptom) { edit(CycleCustomEditorTarget.Edit(symptom)) } } }
    val isFull = store.customSymptoms.size >= CycleCaptureSheet.customSymptomLimit
    HLSettingsActionRow(localizedString("cycle.custom.create.button"), HLSettingsActionRow.Presents.create, enabled = !isFull) { edit(CycleCustomEditorTarget.Create) }
    if (isFull) Text(localizedString("cycle.custom.limit"), HLTextRole.rowSubtitle)
    store.customSymptomsError?.let { HLFormErrorText(it) }
}

@Composable
private fun CycleCaptureSheetState.CustomSymptomRow(symptom: CycleCustomSymptomDTO, onEdit: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Image(symptom.safeSystemImage, foregroundStyle = HLText.secondary)
    SymptomRow(symptom.key, symptom.displayLabel ?: localizedString("cycle.custom.unnamed"), Modifier.weight(1f))
    val edit = HLControlWord.edit.text
    // There is no way back for it, so it is asked first.
    val delete = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(title = localizedString("cycle.custom.delete.title")) {
            toggle(symptom.key, isOn = false)
            store.softDeleteCustomSymptom(key = symptom.key)
        },
    )
    HLIconMenuButton("ellipsis", localizedString("cycle.custom.actions"), menu = {
        Button(edit, action = onEdit)
        HLDeleteMenuItem(delete)
    })
}

@Composable
private fun CycleCaptureSheetState.FertilitySection(units: UnitPreferences) = Section(header = header("cycle.capture.fertility.header")) {
    Toggle(hasBBT, { hasBBT = it }) { HLRowTitle(localizedString("cycle.capture.bbt.label")) }
    if (hasBBT) {
        val transform = units.transform(MetricKind.bodyTemperature)
        HLNumberField(
            localizedString("cycle.bbt.axis.temperature"),
            hundredths(transform.display(bbt)),
            { typed -> if (typed != null) bbt = transform.canonical(typed) },
            if (transform.rescales) HLUnit.Fahrenheit else HLUnit.Celsius,
            onState = { bbtEntry = it },
            range = hundredths(transform.display(35.0))..hundredths(transform.display(39.0)),
            fractionDigits = 2..2,
        )
        // A fever or a late reading says nothing about the cycle.
        Toggle(temperatureExcluded, { temperatureExcluded = it }) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                HLRowTitle(localizedString("cycle.capture.bbt.excluded.label"))
                Text(localizedString("cycle.capture.bbt.excluded.hint"), HLTextRole.footnote)
            }
        }
    }
    ChoicePicker("cycle.capture.ovulation.label", ovulationTest, { ovulationTest = it }, CycleOvulationTest.entries, CycleCaptureSheet::ovulationLabel)
    ChoicePicker("cycle.capture.mucus.label", cervicalMucus, { cervicalMucus = it }, CycleCervicalMucus.entries, CycleCaptureSheet::mucusLabel)
}

/** One of several, or "not set". */
@Composable
private fun <Value : Any> ChoicePicker(title: String, selection: Value?, onSelect: (Value?) -> Unit, values: List<Value>, label: (Value) -> String) =
    HLFormPicker(localizedString(title), selection, onSelect, listOf(null) + values) { localizedString(if (it == null) "cycle.capture.option.notSet" else label(it)) }

@Composable
private fun CycleCaptureSheetState.CervixSection() = Section(header = header("cycle.capture.cervix.header")) {
    ChoicePicker("cycle.capture.cervix.position.label", cervixPosition, { cervixPosition = it }, CycleCervixPosition.entries, CycleCaptureSheet::cervixPositionLabel)
    ChoicePicker("cycle.capture.cervix.firmness.label", cervixFirmness, { cervixFirmness = it }, CycleCervixFirmness.entries, CycleCaptureSheet::cervixFirmnessLabel)
    ChoicePicker("cycle.capture.cervix.opening.label", cervixOpening, { cervixOpening = it }, CycleCervixOpening.entries, CycleCaptureSheet::cervixOpeningLabel)
}

@Composable
private fun CycleCaptureSheetState.IntimacySection() = Section(header = header("cycle.capture.intimacy.header")) {
    Toggle(sexualActivity, { sexualActivity = it }) { HLRowTitle(localizedString("cycle.capture.intimacy.active")) }
    if (sexualActivity) Toggle(protectedSex, { protectedSex = it }) { HLRowTitle(localizedString("cycle.capture.intimacy.protected")) }
}

@Composable
private fun CycleCaptureSheetState.TestsAndContraceptionSection() = Section(header = header("cycle.capture.tests.header")) {
    Toggle(intermenstrualBleeding, { intermenstrualBleeding = it }) { HLRowTitle(localizedString("cycle.capture.intermenstrualBleeding.label")) }
    ChoicePicker("cycle.capture.pregnancyTest.label", pregnancyTest, { pregnancyTest = it }, CycleTestResult.entries, CycleCaptureSheet::testResultLabel)
    ChoicePicker("cycle.capture.progesteroneTest.label", progesteroneTest, { progesteroneTest = it }, CycleTestResult.entries, CycleCaptureSheet::testResultLabel)
    ChoicePicker("cycle.capture.contraceptive.label", contraceptive, { contraceptive = it }, CycleContraceptiveKind.entries, CycleCaptureSheet::contraceptiveLabel)
}

@Composable
private fun CycleCaptureSheetState.NoteSection() = Section(header = header("cycle.capture.note.header")) {
    TextField(
        localizedString("cycle.capture.note.placeholder"), note, { note = it.prefixCharacters(CycleCaptureSheet.noteLimit) },
        growsVertically = true, minLines = 2, maxLines = 4,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

internal fun hundredths(value: Double): Double = (value * 100).rounded() / 100

// inlined: HLIconButton: HLIconMenuButton
// omitted: healthKit: writing the day into the health data of the phone, with the sync module
// inlined: periodSection, flowSection, symptomsSection, symptomRow, customSymptomRow, fertilitySection, cervixSection, intimacySection, testsAndContraceptionSection, noteSection, bbtInAccountUnit, bbtUnit, bbtRange, resetForm, commitFromPrompt: in the sections and in the state
