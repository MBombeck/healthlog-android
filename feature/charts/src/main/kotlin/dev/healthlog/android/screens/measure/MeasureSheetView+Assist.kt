package dev.healthlog.android.screens.measure

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLUndoToast
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.CapturedReading
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.stores.captureEntry
import dev.healthlog.android.stores.delete
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** From the person's own readings; until there are any, what this phone remembers. */
internal val MeasureSheetState.recentKinds: List<MetricKind>
    get() = MeasureRecentEntryKinds.kinds(from = store.recent, offered = MeasureSheetView.supportedKinds).ifEmpty {
        MeasureRecentKinds.parse(defaults.string(forKey = MeasureSheetView.recentKindsKey).orEmpty(), MeasureSheetView.supportedKinds).take(MeasureRecentEntryKinds.maximum)
    }

internal val MeasureSheetState.recentLastReadings: Map<MetricKind, Measurement>
    get() = recentKinds.mapNotNull { kind -> MeasureLastValue.reading(of = kind, `in` = store.recent)?.let { kind to it } }.toMap()

@Composable
internal fun MeasureSheetState.LastValueLine() {
    val last = MeasureLastValue.reading(of = kind, `in` = store.recent) ?: return
    MeasureLastValueLine(last, deviates = typedValueDeviates(from = last), units = units)
}

/** Compared in the unit that is stored. */
private fun MeasureSheetState.typedValueDeviates(from: Measurement): Boolean = if (kind == MetricKind.bloodPressure) {
    MeasureLastValueDeviation.deviates(
        LocaleDecimalParser.parse(systolic)?.let(units::canonicalBloodPressure), LocaleDecimalParser.parse(diastolic)?.let(units::canonicalBloodPressure), from,
    )
} else {
    MeasureLastValueDeviation.deviates(kind, LocaleDecimalParser.parse(scalar)?.let { MeasureEntryConversion.canonicalScalar(it, kind, units) }, from)
}

/** What was picked, else the usual one for the time of the reading. */
internal val MeasureSheetState.glucoseContext: GlucoseContext
    get() = pickedGlucoseContext ?: GlucoseContextDefault.context(at = recordedAt, history = store.recent, calendar = ProfileDay.calendar(timeZone))

private val MeasureSheetState.nextKind: MetricKind?
    get() = MeasureRecentEntryKinds.next(after = kind, recent = recentKinds)

/** Saves, keeps the sheet open with empty fields and moves to the next kind this person usually logs. */
@Composable
internal fun MeasureSheetState.SaveAndNextSection() = Section {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    HLSettingsActionRow(
        localizedString("measure.saveAndNext"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("measure-sheet.save-and-next"), icon = "plus",
        subtitle = nextKind?.let { localizedString("measure.saveAndNext.then %@", it.displayName) }, enabled = canSave && !isBusy && !isSaved,
    ) { Task { save(goOn = true, reduceMotion = reduceMotion) } }
}

/** What was saved, with the way back. The one of the shell lies under the sheet. */
@Composable
internal fun MeasureSheetState.ReceiptInSheet(modifier: Modifier) {
    val undo = store.undoCoordinator ?: return
    val receipt = undo.current.takeIf { showsReceiptInSheet } ?: return
    HLUndoToast(
        receipt.message, receipt.ttl.rounded().toInt(), onUndo = { Task { undo.performUndo() } }, onDismiss = { undo.dismiss(UndoCoordinator.DismissReason.userDismissed) },
        modifier.padding(start = HLLayout.pageMargin, end = HLLayout.pageMargin, bottom = HLSpace.md).testTag("measure-sheet.receipt"),
    )
}

/** True: the reading is saved and, unless [goOn], the sheet closes. */
internal suspend fun MeasureSheetState.save(goOn: Boolean = false, reduceMotion: Boolean = false): Boolean {
    val value = enteredValue ?: return false
    val savedKind = kind
    val context = glucoseContext.takeIf { savedKind == MetricKind.glucose }
    var captured: CapturedReading? = null
    val ok = saveGate.submit {
        val entry = store.captureEntry(savedKind, value, note.ifEmpty { null }, context, fixReadingTime())
        captured = entry
        (entry as? CapturedReading.Failed)?.error
    }
    // A tap while the first save is still running does nothing.
    if (!ok && saveGate.error == null) return false
    val saved = captured?.row
    if (!ok || saved == null) {
        saveErr += 1
        failedGoingOn = goOn
        saveError = saveGate.error ?: HLError.Unknown(localized("Save failed. Please try again."))
        return false
    }
    persistRecentKind(savedKind)
    saveOk += 1
    // The list's own deletion, with a way back of its own. A reading that still waits is withdrawn.
    store.undoCoordinator?.enqueue(MeasureEntryWording.receipt(savedKind, value, units)) { store.delete(saved) }
    if (goOn) {
        // The saved values stand until it is clear where the form goes, so nobody types into a field that is about to change.
        val step = secondReadingStep(after = savedKind)
        showsReceiptInSheet = true
        clearFields()
        if (step != null) stayForSecondReading(step) else moveToNextKind()
        return true
    }
    // The check draws before the sheet goes.
    isSaved = true
    val step = coroutineScope {
        val answer = async { secondReadingStep(after = savedKind) }
        delay(if (reduceMotion) 300.milliseconds else 600.milliseconds)
        answer.await()
    } ?: return true
    // The week waits for the pair: the sheet stays.
    isSaved = false
    showsReceiptInSheet = true
    clearFields()
    stayForSecondReading(step)
    return false
}

/** "Try again": the same save. True closes the sheet, which iOS leaves open. */
internal suspend fun MeasureSheetState.saveAgain(reduceMotion: Boolean): Boolean {
    val goesOn = failedGoingOn
    return save(goesOn, reduceMotion) && !goesOn
}

/** What is typed, in the unit it is stored in. Null when nothing usable is. */
internal val MeasureSheetState.enteredValue: MeasurementValue?
    get() = when (kind) {
        MetricKind.bloodPressure -> {
            val upper = LocaleDecimalParser.parse(systolic)?.let(units::canonicalBloodPressure)
            val lower = LocaleDecimalParser.parse(diastolic)?.let(units::canonicalBloodPressure)
            if (upper == null || lower == null) null else MeasurementValue.BloodPressure(upper, lower)
        }
        MetricKind.painNRS -> MeasurementValue.Scalar(PainScoreInput.clamp(painScore).toDouble())
        else -> LocaleDecimalParser.parse(scalar)?.let { MeasurementValue.Scalar(MeasureEntryConversion.canonicalScalar(it, kind, units)) }
    }

private fun MeasureSheetState.persistRecentKind(picked: MetricKind) {
    defaults.set(picked.rawValue, forKey = MeasureSheetView.lastKindKey)
    val known = defaults.string(forKey = MeasureSheetView.recentKindsKey).orEmpty()
    defaults.set(MeasureRecentKinds.push(picked, known, MeasureSheetView.supportedKinds, MeasureSheetView.recentKindLimit), forKey = MeasureSheetView.recentKindsKey)
}

/** The time stays: one sitting, one moment. */
private fun MeasureSheetState.clearFields() {
    systolic = ""
    diastolic = ""
    scalar = ""
    painScore = 0
    note = ""
    pickedGlucoseContext = null
}

private fun MeasureSheetState.moveToNextKind() {
    secondReading = null
    nextKind?.let { kind = it }
    focusRequests += 1
}

// omitted: ReviewPromptCoordinator: the question for a review in the store is its own package
// inlined: glucoseContextSelection, lastValueLine, receiptInSheet, saveAndNextSection: the picker and the functions above
