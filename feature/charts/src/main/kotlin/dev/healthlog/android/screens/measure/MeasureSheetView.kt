package dev.healthlog.android.screens.measure

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLConfirmGlyph
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.WheelPicker
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.MeasurementRanges.BloodPressureComponent
import dev.healthlog.android.models.MeasurementRanges.ValidationOutcome
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.transform
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.screens.shared.FormSaveGate
import dev.healthlog.android.screens.insights.BloodPressureWeekGate
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MeasurementsStore
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import java.time.Instant
import java.time.ZoneId

object MeasureSheetView {
    /** Every kind here has an arm in the body of the create; one without would be an invitation the app cannot keep. */
    val supportedKinds: List<MetricKind> = listOf(
        MetricKind.bloodPressure, MetricKind.pulse, MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.respiratoryRate, MetricKind.glucose, MetricKind.spo2,
        MetricKind.bodyTemperature, MetricKind.painNRS, MetricKind.weight, MetricKind.bodyFat, MetricKind.bodyWater, MetricKind.boneMass,
        MetricKind.waistCircumference, MetricKind.gripStrength, MetricKind.vo2Max,
    )

    internal const val lastKindKey = "measure.lastKind"
    internal const val recentKindsKey = "measure.recentKinds"
    internal const val recentKindLimit = 5

    /** What was logged last on this phone, and the blood pressure before the first time. */
    fun lastKind(defaults: UserDefaults): MetricKind =
        defaults.string(forKey = lastKindKey)?.let { MetricKind.entries.fromRawValue(it) }?.takeIf { it in supportedKinds } ?: MetricKind.bloodPressure

    /** The example in the unit that is typed. */
    internal fun placeholder(kind: MetricKind, units: UnitPreferences): String {
        val transform = units.transform(kind)
        val example = MeasurePlaceholder.examples[kind]
        return if (transform.rescales && example != null) transform.formatted(example.value) ?: MeasurePlaceholder.text(kind) else MeasurePlaceholder.text(kind)
    }
}

/** One of two fields beside each other. */
internal fun Modifier.half(row: RowScope?): Modifier = if (row == null) this else with(row) { this@half.weight(1f) }

/** The `@State` of the sheet. What it does with it lies in the two files beside this one, as in Swift. */
class MeasureSheetState(
    internal val store: MeasurementsStore,
    internal val units: UnitPreferences,
    /** Null where the server has no such week. */
    internal val weekService: BloodPressureWeekServing?,
    internal val defaults: UserDefaults,
    initialKind: MetricKind? = null,
) {
    var kind by mutableStateOf(
        initialKind?.takeIf { it in MeasureSheetView.supportedKinds } ?: MeasureSheetView.lastKind(defaults),
    )
    var systolic by mutableStateOf("")
    var diastolic by mutableStateOf("")
    var scalar by mutableStateOf("")
    var painScore by mutableIntStateOf(0)
    var note by mutableStateOf("")
    var recordedAt: Instant by mutableStateOf(HLClock.now())

    /** The zone of the account when the form opened. One that changes meanwhile moves neither its text nor its time. */
    internal val timeZone: ZoneId = ProfileDay.timeZone

    /** Nothing is measured in the future. */
    internal var recordedAtBound: Instant by mutableStateOf(recordedAt)

    /** Null until somebody picks one: until then the form shows the usual one for the time of the reading. */
    internal var pickedGlucoseContext: GlucoseContext? by mutableStateOf(null)

    /** The second reading the sheet stayed open for, the time it filled in for it, and that of the first. */
    var secondReading: BloodPressureWeek.NextStep? by mutableStateOf(null)
        internal set
    internal var secondReadingPrefill: Instant? = null
    internal var firstReadingAt: Instant? = null
    internal var weekIsRunning = false
    internal var isAskingForStep by mutableStateOf(false)

    internal var showsReceiptInSheet by mutableStateOf(false)
    var isSaved by mutableStateOf(false)
        internal set
    var saveError: HLError? by mutableStateOf(null)
        internal set

    /** Whether the save that failed was to go on to the next reading. */
    internal var failedGoingOn = false
    internal val saveGate = FormSaveGate()

    /** Counts what is felt and where the keyboard goes back to the first field. */
    internal var saveOk by mutableIntStateOf(0)
    internal var saveErr by mutableIntStateOf(0)
    internal var focusRequests by mutableIntStateOf(0)

    internal val isBusy: Boolean get() = isAskingForStep || saveGate.isSaving

    /** The kind and the time are where the sheet opens; only what is typed is lost with it. */
    internal val isDirty: Boolean
        get() = systolic.isNotEmpty() || diastolic.isNotEmpty() || scalar.isNotEmpty() || painScore != 0 || note.isNotEmpty()

    private val scalarOutcome get() = MeasureEntryValidation.validateScalar(scalar, kind, units)
    private val systolicOutcome get() = MeasureEntryValidation.validateBloodPressure(systolic, BloodPressureComponent.systolic, units)
    private val diastolicOutcome get() = MeasureEntryValidation.validateBloodPressure(diastolic, BloodPressureComponent.diastolic, units)

    val canSave: Boolean
        get() = when (kind) {
            MetricKind.bloodPressure -> systolicOutcome == ValidationOutcome.ok && diastolicOutcome == ValidationOutcome.ok &&
                MeasureEntryValidation.bloodPressureOrderIsValid(systolic, diastolic)
            MetricKind.painNRS -> PainScoreInput.isValid(painScore)
            else -> scalarOutcome == ValidationOutcome.ok
        }

    internal val systolicErrorMessage: String?
        get() = MeasureEntryValidation.localizedError(systolicOutcome, MetricKind.bloodPressure, BloodPressureComponent.systolic, units)
    internal val diastolicErrorMessage: String?
        get() = MeasureEntryValidation.localizedError(diastolicOutcome, MetricKind.bloodPressure, BloodPressureComponent.diastolic, units)
    internal val scalarErrorMessage: String? get() = MeasureEntryValidation.localizedError(scalarOutcome, kind, units = units)
}

/** The sheet with the stores of the app. The week is asked only where the server has it. */
fun MeasureSheetState(container: AppContainer, kind: MetricKind?) = MeasureSheetState(
    container.measurementsStore, container.settingsStore.unitPreferences,
    weekService = container.overview.bloodPressureWeekRepo.takeIf { BloodPressureWeekGate.isOpen(MetricKind.bloodPressure, ServerFeatureKeys.observed.value) },
    container.defaults, kind,
)

/** Logs one reading, or several one after the other. */
@Composable
fun MeasureSheetView(state: MeasureSheetState) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val dismiss = LocalDismiss.current
    HLSheetScaffold(
        localizedString("Measurement"), action = HLSheetAction.save(isEnabled = state.canSave && !state.isSaved) { state.save(reduceMotion = reduceMotion) },
        isDirty = state.isDirty, isBusy = state.isBusy,
    ) {
        Box(Modifier.fillMaxSize()) {
            HlErrorBannerOverlay(state.saveError, Modifier.testTag("measure-sheet.save-error.banner"), retry = { Task { if (state.saveAgain(reduceMotion)) dismiss() } }) {
                state.Fields(Modifier.takesNoInput(state.isAskingForStep))
            }
            // Always there and undrawn, so that it draws itself once the save lands, on a calm disc over the text of the form.
            Box(Modifier.align(Alignment.Center).then(if (state.isSaved) Modifier.background(HLSurface.primary, Circle) else Modifier).padding(HLSpace.md)) {
                HLConfirmGlyph(state.isSaved, font = Font.hlIcon(HLIconSize.cover), foregroundStyle = HLColor.statusOK)
            }
            state.ReceiptInSheet(Modifier.align(Alignment.BottomCenter))
        }
    }
    val haptics = LocalHapticFeedback.current
    OnChange(state.saveOk) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    OnChange(state.saveErr) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    LaunchedEffect(state.kind == MetricKind.bloodPressure) { state.lookForRunningWeek() }
    // Whoever types on has moved past the failure.
    OnChange(listOf(state.systolic, state.diastolic, state.scalar, state.painScore, state.note, state.kind)) { _, _ -> state.saveError = null }
}

@Composable
private fun MeasureSheetState.Fields(modifier: Modifier) = HLForm(modifier) {
    val focus = remember { FocusRequester() }
    Section {
        MeasureRecentKindRows(recentKinds, recentLastReadings, kind, units) { kind = it }
        HLFormPicker(
            localizedString("Metric"), kind, { kind = it }, MeasureSheetView.supportedKinds, Modifier.testTag("measure-sheet.kind.picker"),
            systemImage = { it.descriptor.sfSymbol },
        ) { it.displayName }
    }
    Section(header = { HLSectionHeader(localizedString("Value")) }) {
        when (kind) {
            MetricKind.bloodPressure -> BloodPressureFields(focus)
            MetricKind.painNRS -> PainNRSPicker()
            else -> {
                HLNumericField(
                    kind.displayName, MeasureSheetView.placeholder(kind, units), scalar, { scalar = it }, "measure-sheet.scalar.field",
                    unit = MeasureEntryConversion.entrySuffix(kind, units), focus = focus,
                )
                scalarErrorMessage?.let { InlineRangeError(it, "measure-sheet.scalar.error") }
            }
        }
        LastValueLine()
    }
    if (kind == MetricKind.glucose) {
        Section(header = { HLSectionHeader(localizedString("Context")) }) {
            HLFormPicker(
                localizedString("Context"), glucoseContext, { pickedGlucoseContext = it }, GlucoseContext.entries, Modifier.testTag("measure-sheet.glucose-context.picker"),
            ) { localizedString(it.displayResource) }
        }
    }
    Section(header = { HLSectionHeader(localizedString("measurement.form.recordedAt.section")) }) {
        DatePicker(recordedAt, { recordedAt = it }, Modifier.testTag("measure-sheet.recordedAt.picker"), latest = recordedAtBound, zone = timeZone) {
            HLRowTitle(localizedString("measurement.form.recordedAt.label"))
        }
    }
    Section(header = { HLSectionHeader(localizedString("Note")) }) {
        TextField(localizedString("Optional"), note, { note = it }, Modifier.testTag("measure-sheet.note"), growsVertically = true, minLines = 2, maxLines = 4)
    }
    SaveAndNextSection()
    // The wheel of the pain takes no keyboard.
    if (kind != MetricKind.painNRS) HlFocusOnSettle(focus)
    OnChange(focusRequests) { _, _ -> if (kind != MetricKind.painNRS) focus.requestFocus() }
}

@Composable
private fun MeasureSheetState.BloodPressureFields(focus: FocusRequester) {
    SecondReadingLine()
    val placeholders = MeasureEntryValidation.bloodPressurePlaceholders(units)
    val unit = units.bloodPressure.unitSuffix
    HLAdaptiveStack { row ->
        HLNumericField(
            localizedString("Systolic"), placeholders.systolic, systolic, { systolic = it }, "measure-sheet.systolic.field", Modifier.half(row),
            spokenUnit = unit, focus = focus, hasNext = true,
        )
        if (row != null) Text("/", foregroundStyle = HLText.secondary)
        HLNumericField(localizedString("Diastolic"), placeholders.diastolic, diastolic, { diastolic = it }, "measure-sheet.diastolic.field", Modifier.half(row), unit = unit)
    }
    systolicErrorMessage?.let { InlineRangeError(it, "measure-sheet.systolic.error") }
    diastolicErrorMessage?.let { InlineRangeError(it, "measure-sheet.diastolic.error") }
    MeasureEntryValidation.bloodPressureOrderError(systolic, diastolic)?.let { InlineRangeError(it, "measure-sheet.order.error") }
}

/** A wheel gives nothing but a whole number from 0 to 10. */
@Composable
private fun MeasureSheetState.PainNRSPicker() = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    WheelPicker(localizedString("Pain level"), PainScoreInput.range.map { "$it" }, painScore, { painScore = it }, "measure-sheet.pain-nrs.picker")
    Text(localizedString("0 = no pain · 10 = worst imaginable"), HLTextRole.rowSubtitle)
}

/** The hint under a field whose number cannot be right. */
@Composable
internal fun InlineRangeError(message: String, identifier: String) = HLFormErrorText(message, Modifier.testTag(identifier), Font.hlCaption)

/** The keyboard stays up, so the way on is as smooth as without the question. */
private fun Modifier.takesNoInput(on: Boolean): Modifier = if (!on) {
    this
} else {
    pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
}

object HLNumericField {
    /** "Systolic, mmHg", never the example in the empty field. */
    fun accessibilityName(title: String, unit: String?): String = if (unit.isNullOrEmpty()) title else "$title, $unit"
}

/** A number written large, with its unit at the end. [spokenUnit] is read where no unit stands: the upper value of a blood pressure. */
@Composable
internal fun HLNumericField(
    title: String,
    placeholder: String,
    value: String,
    onChange: (String) -> Unit,
    identifier: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    spokenUnit: String? = null,
    focus: FocusRequester? = null,
    /** The keyboard leads on to the next field. */
    hasNext: Boolean = false,
) = Column(modifier, Arrangement.spacedBy(HLSpace.xxs)) {
    val hidden = Modifier.semantics { hideFromAccessibility() }
    val name = HLNumericField.accessibilityName(title, unit ?: spokenUnit)
    Text(title, HLTextRole.rowSubtitle, hidden)
    Row(Modifier.fillMaxWidth().hlFieldPlate(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextField(
                placeholder, value, onChange,
                (if (focus == null) Modifier else Modifier.focusRequester(focus)).testTag(identifier).semantics { contentDescription = name },
                Font.hlMetric(scaledMetric(28.dp, relativeTo = Font.TextStyle.title2)), HLText.primary,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (hasNext) ImeAction.Next else ImeAction.Done),
            )
        }
        // The unit is never cut; the field gives way.
        if (!unit.isNullOrEmpty()) Text(unit, HLTextRole.factLabel, hidden)
    }
}

// omitted: measuredHeight: the height of a form sheet on an iPad
// inlined: didSeedKind, lastKindRaw, recentKindsRaw: read when the state is made and written by persistRecentKind
// inlined: symbol: the picker asks the descriptor
// inlined: painNRSPicker, inlineRangeError: PainNRSPicker, InlineRangeError
// inlined: persistRecentKind: MeasureSheetView+Assist.kt
// inlined: primaryFocused: HlFocusOnSettle
// inlined: ErrorBanner: HlErrorBannerOverlay
// inlined: HLRowTitle: HLFormPicker
// omitted: hlFormSheetHeight: the height of a form sheet on an iPad
// inlined: hlAnimation: the banner and the receipt move by themselves
