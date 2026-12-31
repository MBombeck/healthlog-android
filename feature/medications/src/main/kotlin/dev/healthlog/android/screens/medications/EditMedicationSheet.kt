package dev.healthlog.android.screens.medications

import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLClosingAction
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheet
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.designsystem.scrollAnchor
import dev.healthlog.android.designsystem.scrollDismissesKeyboard
import dev.healthlog.android.designsystem.simultaneousTap
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.canManageMedications
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.models.offersAutoMarkTakenSwitch
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.readTodayAfterDelete
import dev.healthlog.android.stores.settledDoses
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

object EditMedicationSheet {
    /** Where the sheet opens. */
    enum class Landing {
        /** At the top, the name focused. */
        top,

        /** At the packaging rows, nothing focused: "Change dose" under the courses. */
        dose,

        /** At the plan, nothing focused: a medication from the phone's health data that came without one. */
        schedule,
        ;

        /** What the sheet scrolls to once it stands. Null keeps the top. */
        val scrollAnchor: String?
            get() = when (this) {
                top -> null
                dose -> packagingAnchor
                schedule -> scheduleAnchor
            }
    }

    const val packagingAnchor = "EditMedication.packaging"
    const val scheduleAnchor = "EditMedication.schedule"
}

/** The `@State` of [EditMedicationSheet], filled from the medication once. The subviews are the extensions below and in the files beside. */
class EditMedicationSheetState(
    val medication: Medication,
    internal val container: AppContainer,
    internal val onSaved: () -> Unit,
) {
    internal val store: MedicationsStore get() = container.medicationsStore
    private val prefill = EditMedicationFormState.from(medication)

    var name by mutableStateOf(prefill.name)
    var dose by mutableStateOf(prefill.dose)
    var note by mutableStateOf(prefill.note)
    private val openedTimes = ScheduleTimeRow.rows(prefill.editorTimes)
    var times by mutableStateOf(openedTimes)
    var category by mutableStateOf(MedicationCategoryPick.of(prefill, stored = medication.category))
    val categories = MedicationCategoriesModel()
    var treatmentClass by mutableStateOf(prefill.treatmentClass)
    var dosesPerUnitText by mutableStateOf(prefill.dosesPerUnitText)
    var unitsPerDose by mutableStateOf(prefill.unitsPerDose)

    /** What was chosen per time since the sheet opened. Without the server's raw values in the write, a rebuilt plan would lose them. */
    var slotDoseIntents: SlotDoseIntents by mutableStateOf(emptyMap())
    var notificationsEnabled by mutableStateOf(prefill.notificationsEnabled)
    var deliveryForm by mutableStateOf(prefill.deliveryForm)
    var trackInjectionSites by mutableStateOf(prefill.trackInjectionSites)
    var allowedInjectionSites by mutableStateOf(prefill.allowedInjectionSites)

    var cadenceKind by mutableStateOf(prefill.cadenceKind)
        private set
    var cadenceSub by mutableStateOf(prefill.cadenceSub)
    var startsOn by mutableStateOf(prefill.startsOn)
    var endsOn by mutableStateOf(prefill.endsOn)

    /** Read from the rhythm; the course row has no switch of its own. */
    val isOneShot: Boolean
        get() = cadenceKind == CadenceKind.oneShot

    var intake by mutableStateOf(MedicationTrackIntakeFormValue(tracked = prefill.trackIntake, server = prefill.serverTrackIntake))
    var autoMarkTaken by mutableStateOf(prefill.autoMarkTaken)
    var graceEnabled by mutableStateOf(prefill.editorGraceEnabled)
    var graceMinutes by mutableIntStateOf(prefill.graceMinutes ?: 60)
    var criticalAlarmEnabled by mutableStateOf(medication.criticalAlarmEnabled == true)

    var isSaving by mutableStateOf(false)
        private set
    var saveError: HLError? by mutableStateOf(null)
        private set
    internal var isProcessingLifecycle by mutableStateOf(false)
    internal var lifecycleError: HLError? by mutableStateOf(null)
    internal var showEndConfirm by mutableStateOf(false)
    internal val closing = HLClosingAction()

    /** Each one more is a tick under the finger. */
    internal var saveTick by mutableIntStateOf(0)
    internal var saveErrorTick by mutableIntStateOf(0)

    var focusedField: MedicationEditorFocus.Field? by mutableStateOf(null)
        private set
    private val focusRequesters = MedicationEditorFocus.Field.entries.associateWith { FocusRequester() }

    /** False when the rows have more than one rhythm: then each is edited on its own and this form never rebuilds them. */
    val scheduleEditable: Boolean = MedicationScheduleRows.isEditableAsOne(medication.displaySchedule.entries)

    private val formFingerprint: List<Any?>
        get() = listOf(
            name, dose, note, ScheduleTimeRow.times(times), category, categories.newName, treatmentClass, dosesPerUnitText, unitsPerDose, slotDoseIntents,
            notificationsEnabled, deliveryForm, trackInjectionSites, allowedInjectionSites, cadenceKind, cadenceSub, startsOn, endsOn, intake,
            autoMarkTaken, graceEnabled, graceMinutes, criticalAlarmEnabled,
        )

    /** The form as it opened. */
    private val baseline = formFingerprint

    val isDirty: Boolean
        get() = formFingerprint != baseline

    /** Stored time to current time, matched by row identity so label, dose, units and windows move with a changed time. */
    internal val moves: Map<TimeOfDay, TimeOfDay>
        get() {
            val byId = openedTimes.associate { it.id to it.time }
            return buildMap {
                for (row in times) {
                    val stored = byId[row.id] ?: continue
                    put(stored, row.time)
                }
            }
        }

    internal fun onTimesChanged(updated: List<ScheduleTimeRow>) {
        val before = times.associate { it.id to it.time }
        val stepMoves = buildMap {
            for (row in updated) {
                val prev = before[row.id] ?: continue
                if (prev != row.time) put(prev, row.time)
            }
        }
        if (stepMoves.isNotEmpty()) slotDoseIntents = MedicationScheduleRows.movedSlots(slotDoseIntents, stepMoves)
        times = updated
    }

    internal val medicationDoseChanged: Boolean
        get() = unitsPerDose != prefill.unitsPerDose
    internal val slotDoseBaseline: Map<String, Double>
        get() = MedicationScheduleRows.movedSlots(prefill.slotUnitsPerDose, moves)
    internal val serverEffectiveDose: Map<String, Double>
        get() = MedicationScheduleRows.movedSlots(prefill.serverEffectiveUnitsPerDose, moves)

    /** The record in use lets the caller change medications. Signed out or unknown reads as the own one; the server refuses otherwise. */
    internal val canManageMedications: Boolean
        get() = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.canManageMedications ?: true

    // MARK: Focus

    internal fun focus(event: MedicationEditorFocus.Event, focusManager: FocusManager) {
        val next = MedicationEditorFocus.resolve(event, from = focusedField)
        // Nothing to move. The field of another section keeps its keyboard, as it does on iOS.
        if (next == focusedField) return
        focusedField = next
        if (next == null) focusManager.clearFocus() else focusRequesters.getValue(next).requestFocus()
    }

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
        times = times.take(EditMedicationFormState.constrainedTimes(ScheduleTimeRow.times(times), kind = newKind).size)
        if (newKind == CadenceKind.asNeeded) graceEnabled = false
    }

    // MARK: Validation

    val isValid: Boolean
        get() = MedicationFormLogic.isValidCore(name = name, dose = dose) &&
            MedicationFormLogic.isDosesPerUnitTextValid(dosesPerUnitText) &&
            categories.isValid(category) &&
            MedicationCadenceLogic.isCadenceValid(
                value = MedicationCadenceLogic.encode(cadenceKind, cadenceSub),
                times = if (cadenceKind == CadenceKind.asNeeded) emptyList() else ScheduleTimeRow.times(times),
                startsOn = startsOn,
                endsOn = endsOn,
                graceMinutes = if (graceEnabled) graceMinutes else null,
            )

    /** The form as a [MedicationEditDraft] over what it opened with. */
    val draft: MedicationEditDraft
        get() = MedicationEditDraft(prefill).copy(
            name = name,
            dose = dose,
            note = note,
            times = ScheduleTimeRow.times(times),
            category = category.builtIn,
            unlistedCategory = category.wire,
            treatmentClass = treatmentClass,
            dosesPerUnitText = dosesPerUnitText,
            unitsPerDose = unitsPerDose,
            notificationsEnabled = notificationsEnabled,
            deliveryForm = deliveryForm,
            trackInjectionSites = trackInjectionSites,
            allowedInjectionSites = allowedInjectionSites,
            cadenceKind = cadenceKind,
            cadenceSub = cadenceSub,
            startsOn = startsOn,
            endsOn = endsOn,
            graceMinutes = if (graceEnabled) graceMinutes else null,
            slotUnitsPerDose = MedicationCadenceLogic.resolveSlotUnitsPerDose(existing = slotDoseBaseline, intents = slotDoseIntents),
            intake = intake,
            autoMarkTaken = autoMarkTaken,
            // Only a change is named: a server that does not know the field is never sent one.
            criticalAlarmEnabled = criticalAlarmEnabled.takeIf { it != (medication.criticalAlarmEnabled == true) },
            moves = moves,
        )

    // MARK: Save

    suspend fun save(): Boolean {
        if (isSaving || !isValid) return false
        isSaving = true
        try {
            saveError = null
            try {
                category = categories.resolve(category, repo = container.medicationsRepo)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                saveError = MedicationCategoriesModel.shown(error)
                saveErrorTick += 1
                return false
            }
            val patch = draft.patch(`for` = medication)
            return when (val outcome = store.update(medication.id, patch)) {
                is MedicationsStore.WriteOutcome.Success, is MedicationsStore.WriteOutcome.Queued -> {
                    saveTick += 1
                    // The open doses of the old times are gone.
                    if (patch.schedules != null) store.readTodayAfterDelete()
                    onSaved()
                    true
                }
                is MedicationsStore.WriteOutcome.Failed -> {
                    saveError = outcome.error
                    saveErrorTick += 1
                    false
                }
            }
        } finally {
            isSaving = false
        }
    }
}

/**
 * The form that changes a medication: from its page, from the long press on its
 * card, and from "Change dose". It opens with what the server holds. The plan
 * travels only when it was touched, so changing the note never rebuilds it.
 */
@Composable
fun EditMedicationSheet(
    container: AppContainer,
    medication: Medication,
    onSaved: () -> Unit,
    landing: EditMedicationSheet.Landing = EditMedicationSheet.Landing.top,
    /** A row of a plan with several rhythms was written while the sheet stays open. */
    onPlanChanged: () -> Unit = {},
    state: EditMedicationSheetState = remember { EditMedicationSheetState(medication, container, onSaved) },
) = with(state) {
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val scroll = remember(scrollState) { ScrollViewProxy(scrollState) }
    HLSheetScaffold(
        localizedString("Edit"),
        action = HLSheetAction.save(isEnabled = isValid) { save() },
        isDirty = isDirty,
        isBusy = isProcessingLifecycle,
    ) {
        // Touching the rhythm or the times takes the keyboard away from above them.
        val scheduleEngagement = Modifier.simultaneousTap { focus(MedicationEditorFocus.Event.ScheduleEditorEngaged, focusManager) }
        HLForm(Modifier.scrollDismissesKeyboard(), scrollState) {
            requiredSection(focusManager)
            if (intake.server != null) MedicationTrackIntakeSection(intake.tracked, { intake = intake.copy(tracked = it) })
            if (scheduleEditable) {
                cadenceSection(scheduleEngagement.scrollAnchor(scroll, EditMedicationSheet.scheduleAnchor))
                if (cadenceKind != CadenceKind.asNeeded) timesSection(scheduleEngagement)
            } else {
                Box(Modifier.scrollAnchor(scroll, EditMedicationSheet.scheduleAnchor)) { MedicationPlanRowsSection(medication, store, onPlanChanged) }
            }
            Section(header = { HLSectionHeader(localizedString("med.schedule.course.section")) }) {
                CourseWindowRow(startsOn, { startsOn = it }, endsOn, { endsOn = it }, isOneShot)
            }
            propertiesSection(Modifier.scrollAnchor(scroll, EditMedicationSheet.packagingAnchor))
            deliverySection()
            if (medication.offersAutoMarkTakenSwitch(canManage = canManageMedications)) {
                MedicationAutoMarkTakenSection(autoMarkTaken, { autoMarkTaken = it }, since = medication.autoMarkTakenSince)
            }
            lifecycleSection()
            saveError?.let { Section { HLFormErrorText(it.userFacingDescription, font = Font.hlSubhead) } }
        }
        OnChange(saveTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
        OnChange(saveErrorTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
        LaunchedEffect(Unit) {
            delay(HLSheet.focusDelay)
            val anchor = landing.scrollAnchor
            if (anchor == null) focus(MedicationEditorFocus.Event.SheetSettled, focusManager) else scroll.scrollTo(anchor, ScrollViewProxy.Anchor.center, 0f, snap())
        }
    }
}

// MARK: - Sections

@Composable
private fun EditMedicationSheetState.requiredSection(focusManager: FocusManager) = Section {
    HLFormField(localizedString("med.form.name.label")) {
        TextField(
            localizedString("med.form.name.placeholder"), name, { name = it }, Modifier.focused(MedicationEditorFocus.Field.Name).testTag("EditMedication.name"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focus(MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Name), focusManager) }),
        )
    }
    HLFormField(localizedString("med.form.dose.label")) {
        TextField(
            localizedString("med.form.dose.placeholder"), dose, { dose = it }, Modifier.focused(MedicationEditorFocus.Field.Dose).testTag("EditMedication.dose"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus(MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Dose), focusManager) }),
        )
    }
    HLFormField(localizedString("med.form.note.label")) {
        TextField(
            localizedString("med.form.note.placeholder"), note, { note = MedicationNoteWrite.capped(it) }, Modifier.testTag("EditMedication.note"),
            growsVertically = true, minLines = 2,
        )
    }
}

@Composable
private fun EditMedicationSheetState.cadenceSection(modifier: Modifier) =
    Section(modifier, header = { HLSectionHeader(localizedString("med.schedule.cadence.section")) }) {
        CadencePicker(cadenceKind, { onCadenceKind(it) }, cadenceSub, { cadenceSub = it })
        // What the server counted. It is shown and never sent.
        MedicationNextDose.next(
            medication,
            currentDose = store.complianceCardSnapshots[medication.id]?.currentDose,
            settled = store.settledDoses(),
            timeZone = store.profileTimeZone,
            now = HLClock.now(),
        )?.let { nextDue ->
            LabeledContent({ HLRowTitle(localizedString("med.schedule.nextDose.label")) }) {
                RelativeDate(nextDue)
            }
        }
    }

/** `Text(_:style: .relative)` as the value of its row: at the end of the line, below its label at the largest sizes. */
@Composable
internal fun RelativeDate(date: Instant) = Text(
    HLDateFormat.relativeTime(date), Modifier.fillMaxWidth(), foregroundStyle = HLText.secondary,
    multilineTextAlignment = if (LocalDynamicTypeSize.current.isAccessibilitySize) TextAlign.Start else TextAlign.End,
)

@Composable
private fun EditMedicationSheetState.timesSection(modifier: Modifier) =
    MedicationTimesSection(times, ::onTimesChanged, MedicationCadenceLogic.maxTimes(cadenceKind), modifier) { time, index ->
        SlotDosePicker(
            timeKey = MedicationFormLogic.formatTime(time),
            index = index,
            intents = slotDoseIntents,
            onIntents = { slotDoseIntents = it },
            baseline = slotDoseBaseline,
            serverEffective = serverEffectiveDose,
            medicationDoseChanged = medicationDoseChanged,
        )
    }

@Composable
private fun EditMedicationSheetState.propertiesSection(packagingAnchor: Modifier) = Section(header = { HLSectionHeader(localizedString("Properties")) }) {
    MedicationCategoryPicker(category, { category = it }, categories, container.medicationsRepo)
    HLFormPicker(localizedString("Class"), treatmentClass, { treatmentClass = it }, MedicationTreatmentClassOption.entries) { it.displayName }
    HLFormPicker(
        localizedString("med.schedule.advanced.deliveryForm.label"), deliveryForm, { deliveryForm = it }, MedicationDeliveryFormOption.offered(stored = deliveryForm),
    ) { it.labelKey }
    InjectionSiteTrackingSection(
        isInjection = deliveryForm == MedicationDeliveryFormOption.injection,
        trackInjectionSites = trackInjectionSites,
        onTrackInjectionSites = { trackInjectionSites = it },
        allowedInjectionSites = allowedInjectionSites,
        onAllowedInjectionSites = { allowedInjectionSites = it },
    )
    Box(packagingAnchor) { MedicationDosesPerUnitField(dosesPerUnitText) { dosesPerUnitText = it } }
    UnitsPerDosePicker(unitsPerDose) { unitsPerDose = it }
    Toggle(notificationsEnabled, { notificationsEnabled = it }) { HLRowTitle(localizedString("Notifications")) }
    if (cadenceKind == CadenceKind.asNeeded || !scheduleEditable) return@Section
    Toggle(graceEnabled, { graceEnabled = it }) { HLRowTitle(localizedString("med.schedule.advanced.grace.toggle")) }
    if (graceEnabled) HLIntStepperRow(localizedString("med.schedule.advanced.grace.label"), graceMinutes, { graceMinutes = it }, 1..1440, null)
}

/**
 * The critical alarm. The choice belongs to the medication and reaches every
 * device, as [dev.healthlog.android.models.DoseAlarmPlan] reads it. Absent for a
 * server that does not send the field. The footer speaks only when the phone
 * lets no alarm through.
 */
@Composable
private fun EditMedicationSheetState.deliverySection() {
    if (medication.criticalAlarmEnabled == null) return
    val isBlocked = criticalAlarmEnabled && container.localReminders?.reminders?.access()?.delivers == false
    Section(
        header = { HLSectionHeader(localizedString("med.edit.delivery.section")) },
        footer = if (isBlocked) {
            { Text(localizedString("med.edit.critical_alarm.denied"), font = Font.hlCaption, foregroundStyle = HLColor.statusWarn) }
        } else {
            null
        },
    ) {
        HLSettingsToggleRow(
            title = localizedString("med.edit.critical_alarm"),
            description = localizedString("med.edit.critical_alarm.footer"),
            isOn = criticalAlarmEnabled,
            onChange = { criticalAlarmEnabled = it },
            accessibilityID = "med.edit.criticalAlarm",
        )
    }
}

// omitted: liveActivityEnabled, liveActivityScope, med.edit.live_activity: Android has no Live Activity
// omitted: criticalAlarmScope, scopePicker, deliveryPreferences, persistDeliveryPreferences: no choice for this device alone; the alarms are planned from the medication of the server
// omitted: requestAlarmAuthorizationIfNeeded, isRequestingAlarmAuth, criticalAlarmDenied: the list asks for the right as soon as a reminder needs it, and its notice names what stands in the way
// inlined: prefillOnce, hasPrefilled, prefill: the state is made from the medication when the sheet opens
// inlined: bindingForTime, slotDoseRow, enforceTimeConstraints, resolvedSlotDoses: ScheduleTimeRow, timesSection, onCadenceKind and draft
// omitted: med_edit_live_activity, med_edit_live_activity_footer: Android has no Live Activity
