package dev.healthlog.android.stores

import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ResolvedReminderPlan
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred

// Which day the list of today is of, and one write for each dose at a time.

// MARK: - The day of the list

/** The calendar day of the account now, the key the list of today is stored under. */
internal val MedicationsStore.accountDayKey: String
    get() = MedicationDayKey.string(timeZone = profileTimeZone)

/**
 * Whether the rows on hand are the list of today as the server (or its stored
 * answer) gave it. A row a tap adds before the list is there does not make one,
 * and neither does a stamp the server confirms after midnight.
 */
internal val MedicationsStore.hasListOfToday: Boolean
    get() = contract.todayListDay == accountDayKey

/** The list on hand was read on another day. */
internal val MedicationsStore.hasListOfAnotherDay: Boolean
    get() = contract.todayListDay != null && !hasListOfToday

/**
 * The rows go to disk under the key of today only when they are the list of
 * today: a mark after midnight, or before the list is there, must not leave a
 * short list behind as that of the day.
 */
internal suspend fun MedicationsStore.writeTodayThrough(swr: SWRCoordinator) {
    if (hasListOfToday) swr.writeThrough(todayIntakesKey, todayIntakes)
}

/** The end of a load: what its answer about today left open. */
internal suspend fun MedicationsStore.settleToday() = rereadDroppedToday()

/** An answer for today that a mark outran was dropped, and there was no list before it: the day is read once more, after the running marks. */
private suspend fun MedicationsStore.rereadDroppedToday() {
    if (!contract.droppedTodayAnswer) return
    contract.droppedTodayAnswer = false
    if (hasListOfToday) return
    runningMarksSettled()
    load(force = true)
}

// MARK: - One write for each dose

/** A mark whose write is under way. */
internal class RunningMark(
    /** What it writes, null when the caller did not say. */
    val status: IntakeStatus?,
) {
    /** How it ended, for marks of the same dose that wait. Null after a sign-out. */
    val outcome = CompletableDeferred<WriteOutcome?>()
}

/** False when a mark of this row is under way. */
internal fun MedicationsStore.beginMark(intakeId: String, status: IntakeStatus? = null): Boolean {
    if (intakeId in runningMarks) return false
    runningMarks = runningMarks + (intakeId to RunningMark(status))
    return true
}

/** Whichever way the write ended. Marks of the same dose that waited get [outcome]. */
internal fun MedicationsStore.endMark(intakeId: String, outcome: WriteOutcome? = null) {
    val ended = runningMarks[intakeId] ?: return
    runningMarks = runningMarks - intakeId
    ended.outcome.complete(outcome)
}

internal sealed interface MarkClaim {
    /** The dose is ours to write; [endMark] lets go of it. */
    data object Claimed : MarkClaim

    /** The write under way said the same, and this is how it ended. */
    data class Settled(val outcome: WriteOutcome) : MarkClaim
}

/**
 * One write for each dose at a time. A second mark that says the same as the
 * running one is that one's outcome, not a success of its own. One that says
 * something else waits and is then written: "taken" after "later" used to be
 * swallowed and answered as saved.
 */
internal suspend fun MedicationsStore.claimMark(intakeId: String, status: IntakeStatus): MarkClaim {
    while (!beginMark(intakeId, status)) {
        val running = runningMarks[intakeId]?.status
        val outcome = markSettled(intakeId)
        if (running == status && outcome != null) return MarkClaim.Settled(outcome)
    }
    return MarkClaim.Claimed
}

/** Null when there is none under way, or when a sign-out ended it. */
private suspend fun MedicationsStore.markSettled(intakeId: String): WriteOutcome? = runningMarks[intakeId]?.outcome?.await()

private suspend fun MedicationsStore.runningMarksSettled() {
    while (true) markSettled(runningMarks.keys.firstOrNull() ?: return)
}

internal fun MedicationIntake.isDose(of: String, at: Instant): Boolean =
    medicationId == of && abs(slot.timeIntervalSince(at)) <= ResolvedReminderPlan.driftTolerance

// inlined: slotAt: `slot` in MedicationsStore+DeleteTruth.kt
// inlined: isMarking: in the store itself, the pages ask it
// inlined: DoseListOfDay, EarlierDose, keepDayBefore, foldDayBefore, reopenDayBefore, foldedDayBefore, dayBefore, dosesOfDayBefore, openDosesOfDayBefore, recheckDayBefore, SlotAnswer, slotAnswers: the dose of last evening stands in MedicationsStore+TapDose.kt
// omitted: DoseDayLedger, keepDoseDays, adoptDoseDays, rowsToKeep, resolvedDosesOfOtherDays: for the watch and the widgets of iOS; the stored list of the day before is read instead
// omitted: Days, asOf, before, checked, clear, day, defaults, defaultsKey, intake, read, rows, today, waiting, write: parts of DoseDayLedger, for the watch and the widgets
