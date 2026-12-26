package dev.healthlog.android.screens.measurements

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseContextEdit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementRanges.BloodPressureComponent
import dev.healthlog.android.models.MeasurementRanges.ValidationOutcome
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.applyingCreatePatch
import dev.healthlog.android.repositories.completed
import dev.healthlog.android.repositories.update
import dev.healthlog.android.screens.measure.HLNumericField
import dev.healthlog.android.screens.measure.InlineRangeError
import dev.healthlog.android.screens.measure.MeasureEditPrefill
import dev.healthlog.android.screens.measure.MeasureEntryConversion
import dev.healthlog.android.screens.measure.MeasureEntryValidation
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.screens.measure.half
import dev.healthlog.android.screens.measure.canonicalBloodPressure
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The `@State` of the form, filled from the reading in the unit and with the places its row shows. */
internal class EditMeasurementSheetState(val measurement: Measurement, private val units: UnitPreferences) {
    private val pressure = measurement.value as? MeasurementValue.BloodPressure
    private val initialScalar = (measurement.value as? MeasurementValue.Scalar)?.let { MeasureEditPrefill.text(it.value, measurement.kind, units) }.orEmpty()
    private val initialSystolic = pressure?.let { MeasureEditPrefill.bloodPressureText(it.systolic, units) }.orEmpty()
    private val initialDiastolic = pressure?.let { MeasureEditPrefill.bloodPressureText(it.diastolic, units) }.orEmpty()

    var scalarText by mutableStateOf(initialScalar)
    var systolicText by mutableStateOf(initialSystolic)
    var diastolicText by mutableStateOf(initialDiastolic)
    var recordedAt: Instant by mutableStateOf(measurement.recordedAt)
    var note by mutableStateOf(measurement.note.orEmpty())

    /** Null is "No context". */
    var glucoseContext: GlucoseContext? by mutableStateOf(measurement.glucoseContext)
    var error: HLError? by mutableStateOf(null)
        private set

    /** The zone of the account when the form opened. One that changes meanwhile moves neither its text nor its time. */
    val timeZone: ZoneId = ProfileDay.timeZone

    /** Nothing is measured in the future; a row that says so already keeps its time. */
    val recordedAtBound: Instant = maxOf(HLClock.now(), measurement.recordedAt)

    /** An older server drops a changed context without a word, so there it is not offered. */
    val canEditGlucoseContext = GlucoseContextEdit.isSupported()

    val isDirty: Boolean
        get() = scalarText != initialScalar || systolicText != initialSystolic || diastolicText != initialDiastolic || note != measurement.note.orEmpty() ||
            recordedAt != measurement.recordedAt || glucoseContext != measurement.glucoseContext

    private val scalarOutcome get() = MeasureEntryValidation.validateScalar(scalarText, measurement.kind, units)
    private val systolicOutcome get() = MeasureEntryValidation.validateBloodPressure(systolicText, BloodPressureComponent.systolic, units)
    private val diastolicOutcome get() = MeasureEntryValidation.validateBloodPressure(diastolicText, BloodPressureComponent.diastolic, units)

    /** A number nobody touched is the one that is stored, and that one may stay whatever it is: a note can be added to it. */
    val isValid: Boolean
        get() = if (pressure == null) {
            scalarText == initialScalar || scalarOutcome == ValidationOutcome.ok
        } else {
            systolicText == initialSystolic && diastolicText == initialDiastolic ||
                systolicOutcome == ValidationOutcome.ok && diastolicOutcome == ValidationOutcome.ok &&
                MeasureEntryValidation.bloodPressureOrderIsValid(systolicText, diastolicText)
        }

    val scalarErrorMessage: String? get() = MeasureEntryValidation.localizedError(scalarOutcome, measurement.kind, units = units)
    val systolicErrorMessage: String?
        get() = MeasureEntryValidation.localizedError(systolicOutcome, MetricKind.bloodPressure, BloodPressureComponent.systolic, units)
    val diastolicErrorMessage: String?
        get() = MeasureEntryValidation.localizedError(diastolicOutcome, MetricKind.bloodPressure, BloodPressureComponent.diastolic, units)

    /**
     * The value to store. A field nobody touched keeps the stored number: what
     * it shows is rounded for reading, and turned back it would move the value a
     * little with every edit of the note.
     */
    fun newValue(): MeasurementValue? {
        if (!isValid) return null
        fun number(text: String, initial: String, stored: Double, canonical: (Double) -> Double): Double? =
            if (text == initial) stored else LocaleDecimalParser.parse(text)?.let(canonical)
        return when (val stored = measurement.value) {
            is MeasurementValue.Scalar ->
                number(scalarText, initialScalar, stored.value) { MeasureEntryConversion.canonicalScalar(it, measurement.kind, units) }?.let { MeasurementValue.Scalar(it) }
            is MeasurementValue.BloodPressure -> {
                val systolic = number(systolicText, initialSystolic, stored.systolic, units::canonicalBloodPressure) ?: return null
                val diastolic = number(diastolicText, initialDiastolic, stored.diastolic, units::canonicalBloodPressure) ?: return null
                MeasurementValue.BloodPressure(systolic, diastolic)
            }
        }
    }

    /** True closes the sheet. */
    suspend fun save(repo: MeasurementsRepository, onSettled: () -> Unit = {}, onSaved: (Measurement) -> Unit): Boolean {
        error = null
        val value = newValue() ?: return false
        val patch = MeasurementPatch.edit(
            measurement, to = value, at = recordedAt, notes = note.ifEmpty { null }, context = glucoseContext, serverTakesContext = canEditGlucoseContext,
        )
        return try {
            onSaved(send(patch, repo, onSettled).completed(after = measurement, glucoseContext = glucoseContext.takeIf { measurement.kind == MetricKind.glucose }))
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: HLError) {
            error = failure
            false
        }
    }

    /** An edit that waits for a connection is saved for the person: the list shows it, the outbox sends it. */
    private suspend fun send(patch: MeasurementPatch, repo: MeasurementsRepository, onSettled: () -> Unit): Measurement = try {
        repo.update(measurement.id, patch = patch, kind = measurement.kind, diastolicId = measurement.bloodPressureDiastolicId).also { onSettled() }
    } catch (failure: HLError) {
        if (!failure.shouldPersistToOutbox) throw failure
        measurement.applyingCreatePatch(patch)
    }
}

/** Corrects one reading: its value, its time, its note. */
@Composable
fun EditMeasurementSheet(
    measurement: Measurement,
    repo: MeasurementsRepository,
    units: UnitPreferences,
    /** The server has the change. Not called while it waits for a connection. */
    onSettled: () -> Unit = {},
    onSaved: (Measurement) -> Unit,
) {
    EditMeasurementSheet(remember(measurement.id) { EditMeasurementSheetState(measurement, units) }, repo, units, onSettled, onSaved)
}

@Composable
internal fun EditMeasurementSheet(state: EditMeasurementSheetState, repo: MeasurementsRepository, units: UnitPreferences, onSettled: () -> Unit = {}, onSaved: (Measurement) -> Unit) {
    HLSheetScaffold(localizedString("Edit"), action = HLSheetAction.save(isEnabled = state.isValid) { state.save(repo, onSettled, onSaved) }, isDirty = state.isDirty) { state.Content(units) }
}

@Composable
private fun EditMeasurementSheetState.Content(units: UnitPreferences) = HLForm {
    val focus = remember { FocusRequester() }
    Section(header = { HLSectionHeader(localizedString("Value")) }) { ValueFields(units, focus) }
    if (measurement.kind == MetricKind.glucose && canEditGlucoseContext) {
        Section(header = { HLSectionHeader(localizedString("Context")) }) {
            HLFormPicker(
                localizedString("Context"), glucoseContext, { glucoseContext = it }, listOf(null) + GlucoseContext.entries,
                Modifier.testTag("edit-measurement.glucose-context.picker"),
            ) { localizedString(it?.displayResource ?: "No context") }
        }
    }
    Section(header = { HLSectionHeader(localizedString("measurement.form.recordedAt.section")) }) {
        DatePicker(
            recordedAt, { recordedAt = it }, Modifier.testTag("edit-measurement.recordedAt.picker"), latest = recordedAtBound, zone = timeZone, stored = measurement.recordedAt,
        ) { HLRowTitle(localizedString("measurement.form.recordedAt.label")) }
    }
    Section(header = { HLSectionHeader(localizedString("Note")) }) {
        TextField(localizedString("Optional"), note, { note = it }, Modifier.testTag("edit-measurement.note"), growsVertically = true, minLines = 2, maxLines = 4)
    }
    error?.let { Section { HLFormErrorText(it.userFacingDescription) } }
    HlFocusOnSettle(focus)
}

/** The fields of the form that logs a reading, so a correction looks like the entry. */
@Composable
private fun EditMeasurementSheetState.ValueFields(units: UnitPreferences, focus: FocusRequester) {
    if (measurement.value is MeasurementValue.BloodPressure) {
        val placeholders = MeasureEntryValidation.bloodPressurePlaceholders(units)
        val unit = units.bloodPressure.unitSuffix
        HLAdaptiveStack { row ->
            HLNumericField(
                localizedString("Systolic"), placeholders.systolic, systolicText, { systolicText = it }, "edit-measurement.systolic.field", Modifier.half(row),
                spokenUnit = unit, focus = focus, hasNext = true,
            )
            if (row != null) Text("/", foregroundStyle = HLText.secondary)
            HLNumericField(localizedString("Diastolic"), placeholders.diastolic, diastolicText, { diastolicText = it }, "edit-measurement.diastolic.field", Modifier.half(row), unit = unit)
        }
        systolicErrorMessage?.let { InlineRangeError(it, "edit-measurement.systolic.error") }
        diastolicErrorMessage?.let { InlineRangeError(it, "edit-measurement.diastolic.error") }
        MeasureEntryValidation.bloodPressureOrderError(systolicText, diastolicText)?.let { InlineRangeError(it, "edit-measurement.order.error") }
    } else {
        HLNumericField(
            measurement.kind.displayName, MeasureSheetView.placeholder(measurement.kind, units), scalarText, { scalarText = it }, "edit-measurement.scalar.field",
            unit = MeasureEntryConversion.entrySuffix(measurement.kind, units), focus = focus,
        )
        scalarErrorMessage?.let { InlineRangeError(it, "edit-measurement.scalar.error") }
    }
}

// inlined: prefill, didPrefill, initialNote, initialRecordedAt, initialGlucoseContext: the state is made from the reading
// inlined: isSaving: HLSheetActionRunner runs one save at a time
// inlined: focusedField, Field: HlFocusOnSettle; the keyboard itself leads from the upper to the lower value
// inlined: parsed, inlineRangeError: in newValue, and InlineRangeError
// inlined: hlText, role rowStatus 0 of 1: InlineRangeError
