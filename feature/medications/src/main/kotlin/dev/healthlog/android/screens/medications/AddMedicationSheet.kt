package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheet
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scrollDismissesKeyboard
import dev.healthlog.android.designsystem.simultaneousTap
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.serverKnowsTrackIntake
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.create
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.delay

/** The `@State` of [AddMedicationSheet], its rules and its save. The private subviews are the extensions below. */
class AddMedicationSheetState {
    // Required fields
    var name by mutableStateOf("")
    var dose by mutableStateOf("")
    var times by mutableStateOf(listOf(ScheduleTimeRow(time = TimeOfDay(hour = 8, minute = 0))))

    // Cadence + course window
    var cadenceKind by mutableStateOf(CadenceKind.daily)
        private set
    var cadenceSub by mutableStateOf(CadenceSubControls.makeDefault())
    var startsOn: Instant? by mutableStateOf(null)
    var endsOn: Instant? by mutableStateOf(null)

    /** Read from the rhythm; the course row has no switch of its own. */
    val isOneShot: Boolean
        get() = cadenceKind == CadenceKind.oneShot

    // Optional / progressive
    var showAdvanced by mutableStateOf(false)
    var category by mutableStateOf(MedicationCategoryOption.other)
    var treatmentClass by mutableStateOf(MedicationTreatmentClassOption.generic)
    var dosesPerUnitText by mutableStateOf("")
    var unitsPerDose: MedicationUnitsPerDose by mutableStateOf(MedicationUnitsPerDose.Whole(1))
    var notificationsEnabled by mutableStateOf(true)
    var deliveryForm by mutableStateOf(MedicationDeliveryFormOption.unspecified)
    var graceEnabled by mutableStateOf(false)
    var graceMinutes by mutableIntStateOf(60)
    var trackInjectionSites by mutableStateOf(false)
    var allowedInjectionSites: Set<InjectionSite> by mutableStateOf(emptySet())
    var trackIntake by mutableStateOf(true)

    // UI state
    var isSaving by mutableStateOf(false)
        private set
    var saveError: HLError? by mutableStateOf(null)
        private set

    /** Each one more is a tick under the finger. */
    var saveTick by mutableIntStateOf(0)
        private set
    var saveErrorTick by mutableIntStateOf(0)
        private set

    /** The form as it opened, for the question before input is thrown away. */
    private var baseline: List<Any?>? = null

    /** Where the focus is. A tap on a field and a keyboard put away by the system arrive here too. */
    var focusedField: MedicationEditorFocus.Field? by mutableStateOf(null)
        private set
    private val focusRequesters = MedicationEditorFocus.Field.entries.associateWith { FocusRequester() }

    /** Everything the person can change. */
    private val formFingerprint: List<Any?>
        get() = listOf(
            name, dose, ScheduleTimeRow.times(times), cadenceKind, cadenceSub, startsOn, endsOn, category, treatmentClass, dosesPerUnitText,
            unitsPerDose, notificationsEnabled, deliveryForm, graceEnabled, graceMinutes, trackInjectionSites, allowedInjectionSites, trackIntake,
        )

    val isDirty: Boolean
        get() = baseline?.let { it != formFingerprint } ?: false

    fun onAppear() {
        if (baseline == null) baseline = formFingerprint
    }

    // MARK: Focus

    /** `focusedField = MedicationEditorFocus.resolve(event, from: focusedField)` */
    internal fun focus(event: MedicationEditorFocus.Event, focusManager: FocusManager) {
        val next = MedicationEditorFocus.resolve(event, from = focusedField)
        // Nothing to move. The field of another section keeps its keyboard, as it does on iOS.
        if (next == focusedField) return
        focusedField = next
        if (next == null) focusManager.clearFocus() else focusRequesters.getValue(next).requestFocus()
    }

    /** `.focused($focusedField, equals: field)` */
    internal fun Modifier.focused(field: MedicationEditorFocus.Field): Modifier = focusRequester(focusRequesters.getValue(field)).onFocusChanged {
        if (it.isFocused) focusedField = field else if (focusedField == field) focusedField = null
    }

    // MARK: Time constraints

    /** The picker's choice, and what follows from it for the course and the times. */
    fun onCadenceKind(newKind: CadenceKind) {
        val oldKind = cadenceKind
        if (newKind == oldKind) return
        cadenceKind = newKind
        val window = MedicationCadenceLogic.courseWindow(
            switchingFrom = oldKind, to = newKind, startsOn = startsOn, endsOn = endsOn, today = CourseWindowRow.today(),
        )
        startsOn = window.startsOn
        endsOn = window.endsOn
        enforceTimeConstraints(newKind)
    }

    /** One time for a rolling rhythm, none for "as needed", eight else, as the server has it. "As needed" has no grace either. */
    private fun enforceTimeConstraints(kind: CadenceKind) {
        times = times.take(maxOf(MedicationCadenceLogic.maxTimes(kind), 0))
        if (kind == CadenceKind.asNeeded) graceEnabled = false
    }

    // MARK: Validation

    val isValid: Boolean
        get() {
            if (!MedicationFormLogic.isValidCore(name = name, dose = dose) || !MedicationFormLogic.isDosesPerUnitTextValid(dosesPerUnitText)) return false
            val value = MedicationCadenceLogic.encode(cadenceKind, cadenceSub)
            return MedicationCadenceLogic.isCadenceValid(
                value = value,
                times = if (cadenceKind == CadenceKind.asNeeded) emptyList() else ScheduleTimeRow.times(times),
                startsOn = startsOn,
                endsOn = endsOn,
                graceMinutes = if (graceEnabled) graceMinutes else null,
            )
        }

    // MARK: Save

    /** True when the sheet may close. */
    suspend fun save(store: MedicationsStore, onSaved: () -> Unit): Boolean {
        if (isSaving || !isValid) return false
        isSaving = true
        try {
            saveError = null
            val value = MedicationCadenceLogic.encode(cadenceKind, cadenceSub)
            val effectiveTimes = if (cadenceKind == CadenceKind.asNeeded) emptyList() else ScheduleTimeRow.times(times)
            // The rows and the flag are one decision, the server refuses either half without the other.
            val write = MedicationCadenceLogic.scheduleWrite(value = value, times = effectiveTimes, graceMinutes = if (graceEnabled) graceMinutes else null)
            val isInjection = deliveryForm == MedicationDeliveryFormOption.injection
            val body = MedicationsRepository.MedicationCreate(
                name = name.trimmingWhitespacesAndNewlines(),
                dose = dose.trimmingWhitespacesAndNewlines(),
                treatmentClass = treatmentClass.wireValue,
                dosesPerUnit = parsedDosesPerUnit,
                unitsPerDose = unitsPerDose.decimalValue,
                category = category.wireValue,
                active = true,
                notificationsEnabled = notificationsEnabled,
                schedules = write.schedules,
                oneShot = if (value.oneShot) true else null,
                startsOn = startsOn?.let { MedicationCadenceLogic.courseDay(it) },
                endsOn = if (value.oneShot) null else endsOn?.let { MedicationCadenceLogic.courseDay(it) },
                deliveryForm = deliveryForm.wireValue,
                // The places belong to an injection only.
                trackInjectionSites = if (isInjection) trackInjectionSites else null,
                allowedInjectionSites = if (isInjection && trackInjectionSites) allowedInjectionSites.mapNotNull { it.serverRawValue }.sorted() else null,
                asNeeded = write.asNeeded,
                trackIntake = MedicationTrackIntakeWrite.create(switchOn = trackIntake, served = store.medications),
            )
            return when (val outcome = store.create(body)) {
                is MedicationsStore.WriteOutcome.Success, is MedicationsStore.WriteOutcome.Queued -> {
                    saveTick += 1
                    onSaved()
                    true
                }
                is MedicationsStore.WriteOutcome.Failed -> {
                    // The sheet stays open.
                    saveError = outcome.error
                    saveErrorTick += 1
                    false
                }
            }
        } finally {
            isSaving = false
        }
    }

    private val parsedDosesPerUnit: Int?
        get() = MedicationFormLogic.parseDosesPerUnit(dosesPerUnitText)

    // MARK: Times

    /** The time of a row as the picker wants it, today on the clock of the device. By the row's id: a removal shifts the places, never the picker. */
    internal fun timeFor(rowID: UUID): Instant {
        val time = times.firstOrNull { it.id == rowID }?.time ?: TimeOfDay(hour = 12, minute = 0)
        val now = HLClock.now()
        return Calendar.current.dateBySettingTime(hour = time.hour, minute = time.minute, of = now)
    }

    internal fun setTimeFor(rowID: UUID, newDate: Instant) {
        val clock = newDate.atZone(HLClock.zone())
        times = times.map { if (it.id == rowID) it.copy(time = TimeOfDay(hour = clock.hour, minute = clock.minute)) else it }
    }
}

/**
 * The form for a new medication, from the "+" of the list. Name and dose are
 * always there, the rhythm decides which rows follow, and what few people need
 * waits behind "Advanced". It closes when the server has taken the medication
 * or the write waits for it; a refusal stands above and nothing is lost.
 */
@Composable
fun AddMedicationSheet(
    onSaved: () -> Unit,
    store: MedicationsStore,
    state: AddMedicationSheetState = remember { AddMedicationSheetState().apply { onAppear() } },
) = with(state) {
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    HLSheetScaffold(
        stringResource(R.string.med_add_title),
        action = HLSheetAction.add(isEnabled = isValid) { save(store, onSaved) },
        isDirty = isDirty,
    ) {
        // Touching the rhythm or the times takes the keyboard away from above them.
        val scheduleEngagement = Modifier.simultaneousTap { focus(MedicationEditorFocus.Event.ScheduleEditorEngaged, focusManager) }
        HLForm(Modifier.scrollDismissesKeyboard()) {
            requiredSection(focusManager)
            if (Medication.serverKnowsTrackIntake(store.medications)) MedicationTrackIntakeSection(trackIntake, { trackIntake = it })
            cadenceSection(scheduleEngagement)
            if (cadenceKind != CadenceKind.asNeeded) scheduleSection(scheduleEngagement)
            courseWindowSection()
            advancedSection()
            saveError?.let { Section { HLFormErrorText(it.userFacingDescription, font = Font.hlSubhead) } }
        }
        OnChange(saveTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
        OnChange(saveErrorTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
        // The name gets the focus once the sheet stands.
        LaunchedEffect(Unit) {
            delay(HLSheet.focusDelay)
            focus(MedicationEditorFocus.Event.SheetSettled, focusManager)
        }
    }
}

// MARK: - Sections

// omitted: sheet, photoOfMedSection, showPhotoOfMedSheet, prefillFields: the photo of a package is read on the iPhone by Apple's text recognition and never leaves it; the first version has no counterpart, and a row that leads nowhere would be worse than none

@Composable
private fun AddMedicationSheetState.requiredSection(focusManager: FocusManager) = Section {
    HLFormField(stringResource(R.string.med_form_name_label)) {
        TextField(
            stringResource(R.string.med_form_name_placeholder), name, { name = it }, Modifier.focused(MedicationEditorFocus.Field.Name),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focus(MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Name), focusManager) }),
        )
    }
    HLFormField(stringResource(R.string.med_form_dose_label)) {
        TextField(
            stringResource(R.string.med_form_dose_placeholder), dose, { dose = it }, Modifier.focused(MedicationEditorFocus.Field.Dose),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            // On iOS the key ends editing without being asked.
            keyboardActions = KeyboardActions(onDone = { focus(MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Dose), focusManager) }),
        )
    }
}

@Composable
private fun AddMedicationSheetState.cadenceSection(scheduleEngagement: Modifier) =
    Section(scheduleEngagement, header = { HLSectionHeader(stringResource(R.string.med_schedule_cadence_section)) }) {
        CadencePicker(cadenceKind, { onCadenceKind(it) }, cadenceSub, { cadenceSub = it })
    }

@Composable
private fun AddMedicationSheetState.scheduleSection(scheduleEngagement: Modifier) =
    Section(scheduleEngagement, header = { HLSectionHeader(stringResource(R.string.med_schedule_times_header)) }) {
        for ((idx, row) in times.withIndex()) {
            key(row.id) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    // The red minus stands first, as in the system's edit mode.
                    if (times.size > 1) {
                        HLDeleteButton(
                            HLDeleteButton.Form.remove,
                            HLDeleteAction.undoable { times = times.filter { it.id != row.id } },
                            title = stringResource(R.string.t_remove_time_ac0b),
                        )
                    }
                    DatePicker(
                        timeFor(row.id),
                        { setTimeFor(row.id, it) },
                        displayedComponents = setOf(DatePickerComponent.hourAndMinute),
                        spokenLabel = localizedString("med.form.time.label %lld", idx + 1),
                    )
                }
            }
        }
        if (times.size < MedicationCadenceLogic.maxTimes(cadenceKind)) {
            HLSettingsActionRow(stringResource(R.string.med_schedule_times_add), HLSettingsActionRow.Presents.create) {
                times = times + ScheduleTimeRow(time = TimeOfDay(hour = 12, minute = 0))
            }
        }
    }

@Composable
private fun AddMedicationSheetState.courseWindowSection() = Section(header = { HLSectionHeader(stringResource(R.string.med_schedule_course_section)) }) {
    CourseWindowRow(startsOn, { startsOn = it }, endsOn, { endsOn = it }, isOneShot)
}

/** The optional rows wait behind the centred "Advanced" and fold out in a card of their own beneath it. */
@Composable
private fun AddMedicationSheetState.advancedSection() = Column {
    HLLinkButton(stringResource(R.string.t_advanced_9f08), Modifier.testTag("med.add.advanced"), isExpanded = showAdvanced) { showAdvanced = !showAdvanced }
    AnimatedVisibility(
        showAdvanced,
        enter = fadeIn(hlAnimation(swiftUISmooth(0.2))) + expandVertically(hlAnimation(swiftUISmooth(0.2))),
        exit = fadeOut(hlAnimation(swiftUISmooth(0.2))) + shrinkVertically(hlAnimation(swiftUISmooth(0.2))),
    ) { Section(Modifier.padding(top = HLLayout.cardGap)) { advancedRows() } }
    // A Live Activity and a critical alarm belong to a medication that exists, so they are set in its editor.
}

@Composable
private fun AddMedicationSheetState.advancedRows() {
    HLFormPicker(stringResource(R.string.t_category_292c), category, { category = it }, MedicationCategoryOption.entries) { it.displayName }
    HLFormPicker(stringResource(R.string.t_class_4f3a), treatmentClass, { treatmentClass = it }, MedicationTreatmentClassOption.entries) { it.displayName }
    HLFormPicker(
        stringResource(R.string.med_schedule_advanced_deliveryform_label), deliveryForm, { deliveryForm = it }, MedicationDeliveryFormOption.entries,
    ) { it.labelKey }
    InjectionSiteTrackingSection(
        isInjection = deliveryForm == MedicationDeliveryFormOption.injection,
        trackInjectionSites = trackInjectionSites,
        onTrackInjectionSites = { trackInjectionSites = it },
        allowedInjectionSites = allowedInjectionSites,
        onAllowedInjectionSites = { allowedInjectionSites = it },
    )
    MedicationDosesPerUnitField(dosesPerUnitText) { dosesPerUnitText = it }
    UnitsPerDosePicker(unitsPerDose) { unitsPerDose = it }
    Toggle(notificationsEnabled, { notificationsEnabled = it }) { HLRowTitle(stringResource(R.string.t_notifications_7880)) }
    if (cadenceKind == CadenceKind.asNeeded) return
    Toggle(graceEnabled, { graceEnabled = it }) { HLRowTitle(stringResource(R.string.med_schedule_advanced_grace_toggle)) }
    if (graceEnabled) HLIntStepperRow(stringResource(R.string.med_schedule_advanced_grace_label), graceMinutes, { graceMinutes = it }, 1..1440, null)
}

// MARK: - Schedule-time row identity

/** A time of the form with an identity of its own. By its place in the list, the next edit after a removal would land on the neighbour. */
data class ScheduleTimeRow(val id: UUID = UUID.randomUUID(), val time: TimeOfDay) {
    companion object {
        fun rows(times: List<TimeOfDay>): List<ScheduleTimeRow> = times.map { ScheduleTimeRow(time = it) }

        fun times(rows: List<ScheduleTimeRow>): List<TimeOfDay> = rows.map { it.time }
    }
}

// MARK: - Option enums

/** What the form offers of the server's `category`. */
enum class MedicationCategoryOption(override val rawValue: String) : RawRepresentable {
    bloodPressure("BLOOD_PRESSURE"),
    vitamin("VITAMIN"),
    supplement("SUPPLEMENT"),
    painRelief("PAIN_RELIEF"),
    allergy("ALLERGY"),
    digestive("DIGESTIVE"),
    thyroid("THYROID"),
    hormone("HORMONE"),
    skin("SKIN"),
    sleepAid("SLEEP_AID"),
    diabetes("DIABETES"),
    antibiotic("ANTIBIOTIC"),
    mentalHealth("MENTAL_HEALTH"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    val wireValue: String
        get() = rawValue

    val displayName: String
        get() = localized(
            when (this) {
                bloodPressure -> "medications.categoryBloodPressure"
                vitamin -> "medications.categoryVitamin"
                supplement -> "medications.categorySupplement"
                painRelief -> "medications.categoryPainRelief"
                allergy -> "medications.categoryAllergy"
                digestive -> "medications.categoryDigestive"
                thyroid -> "medications.categoryThyroid"
                hormone -> "medications.categoryHormone"
                skin -> "medications.categorySkin"
                sleepAid -> "medications.categorySleepAid"
                diabetes -> "medications.categoryDiabetes"
                antibiotic -> "medications.categoryAntibiotic"
                mentalHealth -> "medications.categoryMentalHealth"
                other -> "medications.categoryOther"
            },
        )
}
// omitted: PhotoOfMedSheet: reading a photo of the box comes with the package of the documents
