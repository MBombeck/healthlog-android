package dev.healthlog.android.screens.measure

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.BloodPressureWeekFollowUp
import dev.healthlog.android.util.HLClock
import java.time.Instant

// The second reading of the blood pressure week: after the first one is saved
// the sheet stays open for it, with one line that says when. No clock and no
// countdown; closing the sheet is as easy as ever.

@Composable
internal fun MeasureSheetState.SecondReadingLine() {
    if (secondReading != null) Text(localizedString("bpWeek.second"), HLTextRole.prose, Modifier.testTag("measure-sheet.second-reading"))
}

/** The time the reading is filed under, fixed with the first attempt: "Try again" files the same reading, not a second one. */
internal fun MeasureSheetState.fixReadingTime(): Instant {
    if (secondReading == null) return recordedAt
    recordedAt = BloodPressureWeekFollowUp.recordedAt(recordedAt, secondReadingPrefill, first = firstReadingAt, now = HLClock.now())
    secondReadingPrefill = null
    recordedAtBound = maxOf(recordedAtBound, recordedAt)
    return recordedAt
}

/** Learned while the person types, so that a save without a week goes on at once. */
internal suspend fun MeasureSheetState.lookForRunningWeek() {
    val service = weekService
    if (weekIsRunning || kind != MetricKind.bloodPressure || service == null) return
    weekIsRunning = BloodPressureWeekFollowUp.isRunning(service)
}

/** Whether the week waits for a second reading now that one of [after] is saved. */
internal suspend fun MeasureSheetState.secondReadingStep(after: MetricKind): BloodPressureWeek.NextStep? {
    val service = weekService
    if (!weekIsRunning || after != MetricKind.bloodPressure || service == null) return null
    isAskingForStep = true
    try {
        return BloodPressureWeekFollowUp.step(from = service, now = HLClock::now)
    } finally {
        isAskingForStep = false
    }
}

/** Empty fields for the second reading, at the time it is taken. */
internal fun MeasureSheetState.stayForSecondReading(step: BloodPressureWeek.NextStep) {
    val now = HLClock.now()
    firstReadingAt = recordedAt
    secondReading = step
    kind = MetricKind.bloodPressure
    recordedAtBound = now
    recordedAt = now
    secondReadingPrefill = now
    focusRequests += 1
}

// inlined: weekService: the state is given one only where BloodPressureWeekGate is open
