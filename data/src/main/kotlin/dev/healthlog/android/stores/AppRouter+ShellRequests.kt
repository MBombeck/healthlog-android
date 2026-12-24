package dev.healthlog.android.stores

import dev.healthlog.android.models.MetricKind

/** A form the shell shows as a sheet. */
sealed interface ShellQuickRequest {
    data object Mood : ShellQuickRequest
    data object MedicationQuickIntake : ShellQuickRequest
    data class MeasurePrefill(val kind: MetricKind) : ShellQuickRequest
}

/** The counts the shell and its pages have acted on already. */
data class ShellRequestMarks(
    val mood: Int = 0,
    val medicationQuickIntake: Int = 0,
    val measurePrefill: Int = 0,
    val askCoach: Int = 0,
    val symptomQuickEntry: Int = 0,
)

// A request is something to pick up, not only an edge to watch. A tap on a
// reminder counts one up; with the lock on, the shell is off the screen in that
// moment and never sees it change. So the shell and its pages take every request
// here, when it changes and again when they appear. Each comes out exactly once.

/** The requests nobody has acted on yet. */
fun AppRouter.consumeShellRequests(): List<ShellQuickRequest> = buildList {
    if (moodQuickEntryRequestCount != shellRequestMarks.mood) {
        shellRequestMarks = shellRequestMarks.copy(mood = moodQuickEntryRequestCount)
        add(ShellQuickRequest.Mood)
    }
    if (medicationQuickIntakeRequestCount != shellRequestMarks.medicationQuickIntake) {
        shellRequestMarks = shellRequestMarks.copy(medicationQuickIntake = medicationQuickIntakeRequestCount)
        add(ShellQuickRequest.MedicationQuickIntake)
    }
    if (measurePrefillRequestCount != shellRequestMarks.measurePrefill) {
        shellRequestMarks = shellRequestMarks.copy(measurePrefill = measurePrefillRequestCount)
        consumeMeasurePrefillKind()?.let { add(ShellQuickRequest.MeasurePrefill(it)) }
    }
}

/** The wish for the coach, once. */
fun AppRouter.consumeAskCoachRequest(): Boolean {
    if (askCoachRequestCount == shellRequestMarks.askCoach) return false
    shellRequestMarks = shellRequestMarks.copy(askCoach = askCoachRequestCount)
    return true
}

/** The wish for a symptom, once. */
fun AppRouter.consumeSymptomQuickEntryRequest(): Boolean {
    if (symptomQuickEntryRequestCount == shellRequestMarks.symptomQuickEntry) return false
    shellRequestMarks = shellRequestMarks.copy(symptomQuickEntry = symptomQuickEntryRequestCount)
    return true
}

// omitted: capture, consumeStrandedCaptureTab: "capture" from outside the app, see AppRouter
