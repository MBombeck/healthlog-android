package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.SegmentedPicker
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.IntakeFormWrite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.PlannedDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.offersIntakeActions
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.formDaySlots
import dev.healthlog.android.stores.logIntakeFree
import dev.healthlog.android.stores.takenAtMaxAge
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import java.text.BreakIterator
import java.time.Instant
import java.time.ZoneId

object MedicationIntakeForm {
    /** Where the form stands: on the stack of the capture sheet, or as a sheet of its own. */
    enum class Presentation { pushed, sheet }

    enum class Outcome { taken, skipped }

    /** The server takes no more for a dose. */
    const val doseMaxLength = 50

    /** Its time, with the date when it is of another day than the dose. [zone] is the one of the account, as on the card. */
    fun clock(slot: IntakeSlotAttribution.Slot, takenAt: Instant, zone: ZoneId = HLClock.zone()): String {
        val time = HLTimeFormat.time(slot.instant, UserDefaults.standard, zone)
        val calendar = Calendar(zone)
        return if (calendar.isDate(slot.instant, inSameDayAs = takenAt)) time else "$time (${HLDateFormat.dayMonth(slot.instant, takenAt, calendar = calendar)})"
    }

    fun countNearTitle(slot: IntakeSlotAttribution.Slot, takenAt: Instant, zone: ZoneId = HLClock.zone()): String =
        localized("med.intake_form.count_near", clock(slot, takenAt, zone))

    /** For which dose it counts, in words. Null where there is nothing to say. */
    fun line(`for`: IntakeSlotAttribution, takenAt: Instant, zone: ZoneId = HLClock.zone()): String? = when (`for`) {
        is IntakeSlotAttribution.Counted -> localized("med.intake_form.counts_for", clock(`for`.slot, takenAt, zone))
        is IntakeSlotAttribution.Late -> localized("med.intake_form.counts_for_late", clock(`for`.slot, takenAt, zone))
        is IntakeSlotAttribution.Skip -> localized("med.intake_form.skips", clock(`for`.slot, takenAt, zone))
        is IntakeSlotAttribution.Extra -> {
            val near = `for`.near
            if (near == null) localized("med.intake_form.extra_dose") else localized("med.intake_form.extra_dose_not_for", clock(near, takenAt, zone))
        }
        IntakeSlotAttribution.NoSlot -> localized("med.intake_form.skip_unknown")
        // Not known is not said to be an extra dose.
        IntakeSlotAttribution.Unresolved -> localized("med.intake_form.unresolved")
    }

    internal fun capped(dose: String): String {
        val characters = BreakIterator.getCharacterInstance().apply { setText(dose) }
        val end = characters.next(doseMaxLength)
        return if (end == BreakIterator.DONE) dose else dose.substring(0, end)
    }
}

/** The `@State` of the form. */
internal class IntakeFormState(val store: MedicationsStore, val preselectedMedicationID: String?, startsWithSkip: Boolean, private val cameFor: Instant?) {
    private val firstOutcome = if (startsWithSkip) MedicationIntakeForm.Outcome.skipped else MedicationIntakeForm.Outcome.taken
    var selectedMedicationID by mutableStateOf("")
    var outcome by mutableStateOf(firstOutcome)
    private val openedAt = HLClock.now()
    var takenAt: Instant by mutableStateOf(openedAt)

    /** What was typed. Null while the field shows the planned dose. */
    var doseOverride: String? by mutableStateOf(null)

    /** "Count it for the 08:00 dose." */
    var countNear by mutableStateOf(true)
    var isSaving by mutableStateOf(false)
    var saveError: HLError? by mutableStateOf(null)
    var saveTick by mutableIntStateOf(0)
    var saveErrorTick by mutableIntStateOf(0)

    /** The open doses of a day as the server lists them, with the medication and the day they were asked for. */
    private var answered: Pair<Any, IntakeSlotAttribution.DaySlots>? by mutableStateOf(null)
    val day: Instant get() = MedicationDueRule.calendar(store.profileTimeZone).startOfDay(takenAt)

    /** Those a dose at the chosen time may be for. What was read for another day says nothing about it. */
    val daySlots: IntakeSlotAttribution.DaySlots
        get() {
            val known = answered?.takeIf { it.first == selectedMedicationID to day }?.second ?: return IntakeSlotAttribution.DaySlots.Loading
            if (known !is IntakeSlotAttribution.DaySlots.Known) return known
            return IntakeSlotAttribution.DaySlots.Known(
                IntakeSlotAttribution.inReach(known.slots, takenAt, MedicationDueRule.calendar(store.profileTimeZone)),
            )
        }

    /** Not a record, and not one the server offers no intake for today. */
    val candidates: List<Medication> get() = store.medications.filter { it.countsAsActive && it.offersIntakeActions }
    val medication: Medication? get() = candidates.firstOrNull { it.id == selectedMedicationID }

    /**
     * The dose the button named that led here. Another time is another question, and one that the server's
     * answer covers and does not list as open was answered meanwhile.
     */
    private val cameForSlot: IntakeSlotAttribution.DaySlot?
        get() {
            val at = cameFor?.takeIf { takenAt == openedAt && selectedMedicationID == preselectedMedicationID } ?: return null
            val calendar = MedicationDueRule.calendar(store.profileTimeZone)
            val local = at.atZone(store.profileTimeZone)
            val slot = IntakeSlotAttribution.DaySlot(at, TimeOfDay(local.hour, local.minute))
            return when (val known = answered?.takeIf { it.first == selectedMedicationID to day }?.second) {
                null, IntakeSlotAttribution.DaySlots.Loading -> null
                IntakeSlotAttribution.DaySlots.Unknown -> slot
                is IntakeSlotAttribution.DaySlots.Known -> {
                    val (from, to) = IntakeSlotAttribution.window(takenAt, calendar)
                    known.slots.firstOrNull { it.instant == at } ?: slot.takeIf { at !in from..to }
                }
            }
        }

    /** A time without an open dose in reach has none to skip. */
    val canSkip: Boolean get() = attribution(skipped = true) is IntakeSlotAttribution.Skip

    /** Nothing is said about a day that is still being read. */
    val isLoading: Boolean get() = daySlots == IntakeSlotAttribution.DaySlots.Loading

    /** The person's word, also while the doses of the day are not known. iOS 1.7 then takes it for a dose taken. */
    val isSkipped: Boolean get() = outcome == MedicationIntakeForm.Outcome.skipped
    val attribution: IntakeSlotAttribution get() = attribution(skipped = isSkipped)
    val attributionLine: String? get() = MedicationIntakeForm.line(attribution, takenAt, store.profileTimeZone)

    private fun attribution(skipped: Boolean) = IntakeSlotAttribution.resolve(
        takenAt = takenAt, daySlots = daySlots, skipped = skipped, countNear = countNear, createdAt = medication?.createdAt, cameFor = cameForSlot,
    )

    /** Not before the doses of the day are read or given up on, and a skip only with the dose it skips. */
    val canSave: Boolean
        get() = medication != null && !isSaving && !isLoading &&
            (!isSkipped || attribution is IntakeSlotAttribution.Skip)
    val plannedDose: PlannedDose? get() = medication?.let { IntakeSlotAttribution.configuredDose(it, attribution, store.profileTimeZone) }
    val configuredDose: String get() = plannedDose?.stored.orEmpty()
    val isDirty: Boolean get() = outcome != firstOutcome || doseOverride != null || !countNear
    val emptyState: MedicationLoggingEmptyState?
        get() = if (candidates.isNotEmpty()) null else MedicationLoggingEmptyState.resolve(store.hasLoadedMedications, hasActiveMedications = false)

    fun seedSelection() {
        if (candidates.any { it.id == preselectedMedicationID }) {
            selectedMedicationID = preselectedMedicationID.orEmpty()
        } else if (selectedMedicationID.isEmpty()) {
            selectedMedicationID = candidates.firstOrNull()?.id.orEmpty()
        }
    }

    suspend fun loadDaySlots() {
        val medication = medication ?: return
        val asked: Any = selectedMedicationID to day
        answered = asked to store.formDaySlots(medication, day = takenAt)
    }

    /** True when a sheet of its own may close. */
    suspend fun save(onDone: (MedicationsStore.WriteOutcome) -> Unit): Boolean {
        val medication = medication ?: return false
        if (!canSave) return false
        isSaving = true
        try {
            saveError = null
            val write = IntakeFormWrite(attribution, takenAt, isSkipped, dose = doseOverride ?: configuredDose, configuredDose = configuredDose)
            val result = store.logIntakeFree(
                medicationId = medication.id,
                takenAt = write.takenAt,
                skipped = write.skipped,
                scheduledFor = write.scheduledFor,
                doseTaken = write.doseTaken,
                forceSlotInstant = write.forceSlotInstant,
                extraDose = write.extraDose,
            )
            if (result is MedicationsStore.WriteOutcome.Failed) {
                saveError = result.error
                saveErrorTick += 1
                return false
            }
            saveTick += 1
            onDone(result)
            return true
        } finally {
            isSaving = false
        }
    }
}

/**
 * The one form that logs a dose: which medication, taken or skipped, when, how
 * much, and in words for which dose it counts. More than an hour off its dose a
 * switch decides whether it counts for it.
 */
@Composable
fun MedicationIntakeForm(
    store: MedicationsStore,
    /** Null: the person chooses. */
    preselectedMedicationID: String? = null,
    presentation: MedicationIntakeForm.Presentation = MedicationIntakeForm.Presentation.sheet,
    /** Opened by a "Skipped" that asks first. */
    startsWithSkip: Boolean = false,
    /** The dose the person comes from. It may be skipped however far ahead it is, as long as the time stays. */
    cameFor: Instant? = null,
    /** Not after a refusal: then the form stays with the reason. */
    onDone: (MedicationsStore.WriteOutcome) -> Unit,
) {
    val state = remember { IntakeFormState(store, preselectedMedicationID, startsWithSkip, cameFor) }
    val word = localizedString(if (state.isSkipped) "med.dose.action.skip" else "med.dose.action.take")
    val action = if (state.emptyState != null) {
        HLSheetAction.none
    } else {
        HLSheetAction.confirm(word, isEnabled = state.canSave) { state.save(onDone) }
    }
    when (presentation) {
        MedicationIntakeForm.Presentation.sheet ->
            HLSheetScaffold(localizedString("med.dose.form.title"), action = action, isDirty = state.isDirty, confirmIdentifier = "med.intake_form.save") {
                state.Content()
            }
        MedicationIntakeForm.Presentation.pushed -> {
            HlConfirmBar(action, "med.intake_form.save", isDirty = state.isDirty)
            state.Content()
        }
    }
}

@Composable
private fun IntakeFormState.Content() {
    val haptics = LocalHapticFeedback.current
    OnChange(saveTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    OnChange(saveErrorTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    LaunchedEffect(Unit) { seedSelection() }
    OnChange(selectedMedicationID) { _, _ -> doseOverride = null }
    LaunchedEffect(selectedMedicationID, day) { loadDaySlots() }
    val empty = emptyState
    if (empty != null) {
        MedicationLoggingEmptyStateView(empty, store)
        return
    }
    HLForm {
        MedicationSection()
        if (canSkip || isSkipped) OutcomeSection()
        TimeSection()
        if (!isSkipped) {
            DoseSection()
            attribution.nearSlot?.let { CountNearSection(it) }
        }
        saveError?.let { Section { HLFormErrorText(it.userFacingDescription) } }
    }
}

@Composable
private fun IntakeFormState.MedicationSection() = Section {
    val locked = candidates.firstOrNull { it.id == preselectedMedicationID }
    if (locked != null) {
        LabeledContent({ HLRowTitle(localizedString("med.intake_form.medication")) }) {
            // At the trailing edge, and under its label at the largest sizes.
            val alignment = if (LocalDynamicTypeSize.current.isAccessibilitySize) TextAlign.Start else TextAlign.End
            Text(locked.name, HLTextRole.rowSubtitle, Modifier.fillMaxWidth(), multilineTextAlignment = alignment)
        }
    } else {
        HLFormPicker(
            localizedString("med.intake_form.medication"),
            selection = selectedMedicationID,
            onSelect = { selectedMedicationID = it },
            options = candidates.map { it.id },
            modifier = Modifier.testTag("med.intake_form.medication"),
        ) { id -> candidates.firstOrNull { it.id == id }?.name.orEmpty() }
    }
    medication?.note?.let { MedicationNoteLine(it) }
}

@Composable
private fun IntakeFormState.OutcomeSection() = Section {
    // Swift: HLAdaptiveSegmentedPicker, which becomes a menu where the words do not fit. Two words in segments of fixed type always do.
    SegmentedPicker(
        MedicationIntakeForm.Outcome.entries,
        outcome,
        { outcome = it },
        label = {
            when (it) {
                MedicationIntakeForm.Outcome.taken -> localizedString("med.dose.state.taken")
                MedicationIntakeForm.Outcome.skipped -> localizedString("med.dose.state.skipped")
            }
        },
        modifier = Modifier.testTag("med.intake_form.outcome"),
    )
}

@Composable
private fun IntakeFormState.TimeSection() {
    val now = HLClock.now()
    val line = if (isSkipped && !isLoading) attributionLine else null
    Section(footer = attributionFooter(line)) {
        // Not older than the server takes, and not ahead: a dose is not logged before it is taken.
        DatePicker(
            takenAt,
            { takenAt = it },
            Modifier.testTag("med.intake_form.time"),
            earliest = now.addingTimeInterval(-MedicationsStore.takenAtMaxAge),
            latest = now,
            zone = store.profileTimeZone,
        ) { HLRowTitle(localizedString("med.intake_form.time")) }
    }
}

@Composable
private fun IntakeFormState.DoseSection() = Section(footer = {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Text(localizedString("med.intake_form.dose_hint"), HLTextRole.note)
        if (attribution.nearSlot == null && !isLoading) attributionLine?.let { AttributionLine(it) }
    }
}) {
    HLFormField(localizedString("med.intake_form.dose")) {
        TextField(
            configuredDose.ifEmpty { plannedDose?.text.orEmpty() },
            doseOverride ?: configuredDose,
            { doseOverride = MedicationIntakeForm.capped(it) },
            Modifier.fillMaxWidth().testTag("med.intake_form.dose"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
    }
}

@Composable
private fun IntakeFormState.CountNearSection(near: IntakeSlotAttribution.Slot) =
    Section(footer = attributionFooter(attributionLine)) {
        HLSettingsToggleRow(MedicationIntakeForm.countNearTitle(near, takenAt, store.profileTimeZone), null, countNear, { countNear = it }, accessibilityID = "med.intake_form.count_near")
    }

@Composable
private fun AttributionLine(line: String) = Text(line, HLTextRole.note, Modifier.testTag("med.intake_form.counts_for"))

private fun attributionFooter(line: String?): (@Composable () -> Unit)? = if (line == null) null else { { AttributionLine(line) } }
// inlined: HLAdaptiveSegmentedPicker: two short words always fit, so it is the segmented picker
// omitted: hlConfirmBar: the bar of the capture sheet this form is pushed onto, with that sheet
