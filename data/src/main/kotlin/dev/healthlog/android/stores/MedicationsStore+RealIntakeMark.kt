package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.windowOpens
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.repositories.IntakeAnsweredSlot
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.ReminderIntakeReceipt
import dev.healthlog.android.repositories.TakeBack
import dev.healthlog.android.repositories.UnansweredIntake
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.serverChecksEdits
import dev.healthlog.android.repositories.undo
import dev.healthlog.android.repositories.waitingMark
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.MedicationTakeInstant
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

// The mark of a dose that has a row on the server, from iOS 1.7.3. One thing
// is not as there: iOS sends taken and skipped by the id of the row, and the
// server then writes over whatever the row holds by that time. Here both name
// the slot, as a dose without a row always did, and a dose somebody took
// meanwhile stays and is told.

// inlined: markUndoRePosts: saysMoreThanOpen
// inlined: completedForUndo: MedicationsStore+ExternalTakeUndo.kt, beside the undo that needs it

/** What a mark left. */
internal data class RealIntakeMarkReceipt(
    val outcome: WriteOutcome,
    /** What its undo has to prove. Null when nothing was written, for a second tap, a row that is gone and "later". */
    val mark: UnansweredIntake? = null,
)

internal suspend fun MedicationsStore.markRealIntake(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): RealIntakeMarkReceipt {
    val sessionLease = captureAuthenticatedSessionLease() ?: return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
    // A second tap that says the same is the outcome of the first one. Another choice waits for it.
    (claimMark(intakeId, status) as? MarkClaim.Settled)?.let { return RealIntakeMarkReceipt(it.outcome) }
    var receipt: RealIntakeMarkReceipt? = null
    try {
        receipt = if (authenticatedEffectIsCurrent(sessionLease)) {
            writeRealIntake(intakeId, status, now, injectionSite, sessionLease)
        } else {
            RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
        }
        return receipt
    } finally {
        endMark(intakeId, outcome = receipt?.outcome)
    }
}

private suspend fun MedicationsStore.writeRealIntake(
    intakeId: String,
    status: IntakeStatus,
    now: Instant,
    injectionSite: InjectionSite?,
    sessionLease: AuthenticatedSessionLease,
): RealIntakeMarkReceipt {
    // A reload took the row away meanwhile: nothing is recorded, and the person has to know.
    val original = todayIntakes.firstOrNull { it.id == intakeId } ?: run {
        val notice = HLError.Server(409, "medications.intake.row_gone", localized("med.intake.error.notSaved"))
        error = notice
        return RealIntakeMarkReceipt(WriteOutcome.Failed(notice))
    }
    // A row that shows the dose as taken is changed by somebody who sees it. One that is only behind is not.
    if ((status == IntakeStatus.skipped || status == IntakeStatus.snoozed) && original.status != IntakeStatus.taken) {
        refusedLateMark(original, status)?.let { return RealIntakeMarkReceipt(WriteOutcome.Failed(it.notice)) }
    }
    return when (status) {
        IntakeStatus.snoozed -> snooze(original, now, sessionLease)
        // Already what the tap asks for.
        original.status -> RealIntakeMarkReceipt(WriteOutcome.Success)
        IntakeStatus.taken, IntakeStatus.skipped -> answer(original, status, now, injectionSite, sessionLease)
        IntakeStatus.pending, IntakeStatus.missed, IntakeStatus.unknown -> RealIntakeMarkReceipt(rejectReadOnlyIntakeMutation())
    }
}

private suspend fun MedicationsStore.answer(
    original: MedicationIntake,
    status: IntakeStatus,
    now: Instant,
    injectionSite: InjectionSite?,
    sessionLease: AuthenticatedSessionLease,
): RealIntakeMarkReceipt {
    val slot = original.slot
    val takenAt = MedicationsStore.quickMarkTakenAt(original, status, now, contract.capabilityDefaults)
    val pin = pinBeforeTheWindow(original.medicationId, slot, status, takenAt, opens = original.doseState?.dueAt)
    // So far ahead the dose is an extra one. Its slot stays open and must not look taken for a moment.
    val leavesSlotOpen = status == IntakeStatus.taken && pin == null && MedicationsStore.isExtraDose(slot, takenAt)
    val marked = if (leavesSlotOpen) original else MedicationsStore.optimisticMarkRow(original, status, takenAt)
    showInToday(marked)
    val writeKey = IdempotencyKey()
    val mark = MedicationsStore.ownMark(original.medicationId, status, slot, takenAt, writeKey.raw)
    // What the row said is written back only where the server refuses that once the row has changed, and only to a row this mark was on.
    val before = UnansweredIntake.Before(original, clearsSite = status == IntakeStatus.taken && injectionSite != null)
        .takeIf { original.saysMoreThanOpen && repo.serverChecksEdits && !leavesSlotOpen }
    return try {
        val receipt = repo.recordFromReminderReturningReceipt(
            medicationId = original.medicationId,
            scheduledFor = slot,
            status = status,
            takenAt = takenAt,
            injectionSite = injectionSite,
            forceSlotInstant = pin,
            idempotencyKey = writeKey,
        )
        sessionLease.requireCurrent()
        // The answer may put the dose on another slot, or on none. Then this one is as open as before.
        val isAnswered = !leavesSlotOpen && MedicationsStore.answers(receipt?.slot, slot)
        val settled = if (isAnswered) marked.asSaved(receipt, writeKey) else original
        todayIntakes = todayIntakes.map { if (it.id == original.id) settled else it }
        swr?.let {
            writeTodayThrough(it)
            sessionLease.requireCurrent()
            it.invalidate(intakeSiblingKeys)
            sessionLease.requireCurrent()
        }
        onIntakesDidChange?.invoke()
        if (!isAnswered) readTodayAfterDelete()
        scheduleComplianceRefresh(original.medicationId, sessionLease)
        RealIntakeMarkReceipt(WriteOutcome.Success, mark.copy(before = before.takeIf { isAnswered }).answered(receipt?.rowID, receipt?.syncVersion))
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
        val already = failure as? MedicationAlreadyTaken
        val err = already?.notice ?: IntakeWriteRefusal.explained(failure.asHLError())
        error = err
        if (err.shouldPersistToOutbox) {
            return RealIntakeMarkReceipt(WriteOutcome.Queued, mark.copy(before = before))
        }
        settleRefusedMark(original.id, original, already)
        RealIntakeMarkReceipt(WriteOutcome.Failed(err))
    }
}

/** "Remind me later" names the row: it moves a reminder and changes nothing that was recorded. */
private suspend fun MedicationsStore.snooze(original: MedicationIntake, now: Instant, sessionLease: AuthenticatedSessionLease): RealIntakeMarkReceipt {
    showInToday(MedicationsStore.optimisticMarkRow(original, IntakeStatus.snoozed, now))
    val writeKey = IdempotencyKey()
    return try {
        val saved = repo.record(original.id, IntakeStatus.snoozed, now, writeKey)
        sessionLease.requireCurrent()
        noteOwnMark(original, IntakeStatus.snoozed, now, writeKey.raw, awaitsUpload = false)
        todayIntakes = todayIntakes.map { if (it.id == original.id) saved else it }
        swr?.let {
            writeTodayThrough(it)
            sessionLease.requireCurrent()
            it.invalidate(intakeSiblingKeys)
            sessionLease.requireCurrent()
        }
        onIntakesDidChange?.invoke()
        scheduleComplianceRefresh(original.medicationId, sessionLease)
        RealIntakeMarkReceipt(WriteOutcome.Success)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
        val err = failure.asHLError()
        error = err
        if (err.shouldPersistToOutbox) return RealIntakeMarkReceipt(WriteOutcome.Queued)
        settleRefusedMark(original.id, original, already = null)
        RealIntakeMarkReceipt(WriteOutcome.Failed(err))
    }
}

/** Shown before the server has it. What was under way by then is older. */
internal fun MedicationsStore.showInToday(row: MedicationIntake) {
    bumpMutationGeneration()
    todayIntakes = todayIntakes.map { if (it.id == row.id) row else it }
    onIntakesDidChange?.invoke()
}

/** The row as the next list will bring it. */
internal fun MedicationIntake.asSaved(receipt: ReminderIntakeReceipt?, writeKey: IdempotencyKey): MedicationIntake = copy(
    id = receipt?.rowID ?: id,
    takenVia = if (status == IntakeStatus.taken) "APP" else null,
    syncVersion = receipt?.syncVersion,
    idempotencyKey = writeKey.raw,
)

/** The moment of the tap, or for a past dose on an older server its slot, see [MedicationTakeInstant]. */
internal fun MedicationsStore.Companion.quickMarkTakenAt(original: MedicationIntake, status: IntakeStatus, now: Instant, capabilities: UserDefaults): Instant =
    if (status == IntakeStatus.taken) MedicationTakeInstant.takenAt(slot = original.slot, now = now, defaults = capabilities) else now

/**
 * A tap on a dose is meant for that dose. Before its window opens the server
 * counts it for the plan only when it is told so, else it files an extra dose
 * and this one is asked for again. Null once the window is open, and where the
 * distance alone decides, see [DoseTakeRule]. [opens] is the word of the server,
 * without one the plan says it.
 */
internal fun MedicationsStore.pinBeforeTheWindow(medicationId: String, slot: Instant, status: IntakeStatus, takenAt: Instant, opens: Instant? = null): Instant? {
    if (status != IntakeStatus.taken) return null
    val start = opens ?: medications.firstOrNull { it.id == medicationId }?.windowOpens(slot, profileTimeZone)
    return DoseTakeRule.pinBeforeTheWindow(slot, takenAt, start)
}

internal fun MedicationsStore.Companion.isExtraDose(slot: Instant, takenAt: Instant): Boolean =
    DoseTakeRule.binding(slot = slot, takenAt = takenAt) == DoseTakeRule.Binding.extraDose

/** Whether the answer means the slot the dose was sent for. An older server says nothing. */
internal fun MedicationsStore.Companion.answers(answered: IntakeAnsweredSlot?, slot: Instant): Boolean = when (answered) {
    null, IntakeAnsweredSlot.Unstated -> true
    IntakeAnsweredSlot.NoSlot -> false
    is IntakeAnsweredSlot.Slot -> abs(answered.instant.timeIntervalSince(slot)) <= 60
}

/** The row a mark shows before the server answers. */
internal fun MedicationsStore.Companion.optimisticMarkRow(original: MedicationIntake, status: IntakeStatus, takenAt: Instant): MedicationIntake =
    MedicationIntake(
        id = original.id,
        medicationId = original.medicationId,
        scheduledAt = original.scheduledAt,
        takenAt = if (status == IntakeStatus.taken) takenAt else null,
        status = status,
    )

/** [MedicationTakeInstant] against the server of this store. */
internal fun MedicationsStore.takeInstant(slot: Instant, now: Instant): Instant =
    MedicationTakeInstant.takenAt(slot = slot, now = now, defaults = contract.capabilityDefaults)

/** One after the other. Cancelling the one before lost the figure of another medication, and of the same one too while it was being asked. */
internal fun MedicationsStore.scheduleComplianceRefresh(`for`: String, sessionLease: AuthenticatedSessionLease) {
    val prior = complianceRefreshTask
    complianceRefreshTask = Task {
        prior?.join()
        refreshCardComplianceSnapshot(`for`, sessionLease)
    }
}

/** What an undo has to prove of a mark. */
internal fun MedicationsStore.Companion.ownMark(medicationId: String, status: IntakeStatus, slotAt: Instant, takenAt: Instant, writeKey: String): UnansweredIntake =
    UnansweredIntake(
        medicationId = medicationId, writeKey = writeKey, slotAt = slotAt,
        takenAt = takenAt.takeIf { status == IntakeStatus.taken }, skipped = status == IntakeStatus.skipped,
    )

/** An open or missed dose is open again once the mark is gone. These three say something the server has to be told. */
private val MedicationIntake.saysMoreThanOpen: Boolean
    get() = status == IntakeStatus.taken || status == IntakeStatus.skipped || status == IntakeStatus.snoozed

// MARK: - Undo

/**
 * **The undo of a take or skip on a row of the list.** The row shows [snapshot]
 * at once, exactly as it was, a "later" that still runs with its old end. The
 * server goes back only where the row is what this tap wrote: to an open dose
 * by a delete, to anything it said before by an edit that names the version.
 * A server that does not check the version is not told by the row what to say
 * again, so there the dose is opened and a skip recorded once more by its slot.
 */
internal suspend fun MedicationsStore.undoOwnMark(mark: UnansweredIntake, snapshot: MedicationIntake, sessionLease: AuthenticatedSessionLease) {
    contract.undoingWriteKeys += mark.writeKey
    try {
        takeBackOwnMark(mark, snapshot, sessionLease)
    } finally {
        contract.undoingWriteKeys -= mark.writeKey
    }
}

private suspend fun MedicationsStore.takeBackOwnMark(mark: UnansweredIntake, snapshot: MedicationIntake, sessionLease: AuthenticatedSessionLease) {
    val restores = mark.before != null
    // The mark and its undo both moved the version of the row on.
    val shown = if (snapshot.saysMoreThanOpen) snapshot.copy(syncVersion = null) else snapshot
    // One write for each dose at a time, like a mark.
    if (restores && claimMark(shown.id, shown.status) is MarkClaim.Settled) return
    var undone: TakeBack? = null
    var outcome: WriteOutcome = WriteOutcome.Queued
    val rowID = mark.rowId ?: shown.id
    val marked = todayIntakes.firstOrNull { it.id == rowID }
    // An extra dose has a row of its own, and the planned one is open beside it.
    val stoodBeside = rowID != shown.id && todayIntakes.any { it.id == shown.id }
    try {
        showTakenBack(rowID, shown, stoodBeside)
        undone = takingBack { repo.undo(mark) }
        sessionLease.requireCurrent()
        if (undone == TakeBack.done) outcome = WriteOutcome.Success
        error = null
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        val err = failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) {
            outcome = WriteOutcome.Failed(err)
            if (marked != null) todayIntakes = if (stoodBeside) todayIntakes + marked else todayIntakes.map { if (it.id == shown.id) marked else it }
            onIntakesDidChange?.invoke()
            explainIfChangedSinceSeen(err)
            return refreshCardComplianceSnapshot(shown.medicationId, sessionLease)
        }
        // The undo waits in the outbox. The page shows the dose as before meanwhile.
    } finally {
        if (restores) endMark(shown.id, outcome = outcome)
    }
    if (shown.saysMoreThanOpen) {
        forgetOwnWrite(mark.writeKey)
        showAgain(shown, sessionLease)
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        // Before anything reads: the stored list still has the mark.
        swr?.let { writeTodayThrough(it) }
        if (!authenticatedEffectIsCurrent(sessionLease)) return
    }
    when {
        !restores && shown.status == IntakeStatus.skipped && undone != TakeBack.neverSent -> skipAgain(shown, sessionLease)
        // Its new version, and its new id where the server moved it back.
        restores && shown.status != IntakeStatus.snoozed && outcome == WriteOutcome.Success -> readTodayAfterDelete()
        else -> finishReopenedRow(shown, outcome, writeKey = mark.writeKey, sessionLease = sessionLease)
    }
    refreshCardComplianceSnapshot(shown.medicationId, sessionLease)
}

/**
 * A row as it was. Its own write is noted once more while that still waits: the
 * mark that is taken back had taken the place of the note.
 */
internal suspend fun MedicationsStore.showAgain(before: MedicationIntake, sessionLease: AuthenticatedSessionLease) {
    val waiting = repo.waitingMark(before.medicationId, before.slot)
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    if (todayIntakes.any { it.id == before.id }) {
        showInToday(before)
    } else {
        bumpMutationGeneration()
        todayIntakes = todayIntakes + before
        onIntakesDidChange?.invoke()
    }
    if (waiting == null || before.status == IntakeStatus.snoozed) return
    noteOwnMark(before, before.status, before.takenAt ?: before.scheduledAt, writeKey = waiting.writeKey, awaitsUpload = true)
}

/** The row that said so went with the dose. By the slot, so a dose taken elsewhere meanwhile stays, and behind an undo that still waits. */
private suspend fun MedicationsStore.skipAgain(row: MedicationIntake, sessionLease: AuthenticatedSessionLease) {
    try {
        repo.recordFromReminderReturningReceipt(medicationId = row.medicationId, scheduledFor = row.slot, status = IntakeStatus.skipped)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        val err = (failure as? MedicationAlreadyTaken)?.notice ?: failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) readTodayAfterRefusal()
        return
    }
    swr?.invalidate(listOf(todayIntakesKey) + intakeSiblingKeys)
    readTodayAfterDelete()
}

/** The open dose in the place of the mark. A dose the server gave a row of its own leaves the list. */
private fun MedicationsStore.showTakenBack(rowID: String, open: MedicationIntake, stoodBeside: Boolean) {
    bumpMutationGeneration()
    todayIntakes = if (stoodBeside) {
        todayIntakes.filter { it.id != rowID }.map { if (it.id == open.id) open else it }
    } else {
        todayIntakes.map { if (it.id == rowID) open else it }
    }
    onIntakesDidChange?.invoke()
}

// omitted: OverTake, always, asShown, never: a take stands until the person marks that row, and the server is asked first
// omitted: endSnooze: "later" records nothing and offers no undo; ringing earlier is one tap on the row
// inlined: replaceTodayRow: showInToday, showTakenBack
// inlined: sendUndo: undoOwnMark
