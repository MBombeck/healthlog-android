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
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.takeBackOwnDose
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.MedicationTakeInstant
import dev.healthlog.android.stores.MedicationsStore.IntakeMarkUndo
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

// The mark of a dose that has a row on the server, from iOS 1.7.3. One thing
// is not as there: iOS sends taken and skipped by the id of the row, and the
// server then writes over whatever the row holds by that time. Here both name
// the slot, as a dose without a row always did, and a dose somebody took
// meanwhile stays and is told.

// inlined: markUndoRePosts: undoMarkOnOpenRow, where only a skip is written again
// inlined: withdrawQueuedTake: takeBackOwnDose in MedicationsRepository+SeenIntakes

/** What a mark left: the key it went out under, and the row the server answered with. */
internal data class RealIntakeMarkReceipt(
    val outcome: WriteOutcome,
    /** Null when nothing was written, for a second tap or a row that is gone. */
    val writeKey: String? = null,
    val saved: ReminderIntakeReceipt? = null,
    /** False when the dose certainly never left this device. */
    val mayHaveLanded: Boolean = true,
    /** What the dose said when it went out. */
    val sent: SeenIntake? = null,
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
    // A reload took the row away meanwhile: nothing is recorded, and nothing may say so.
    val original = todayIntakes.firstOrNull { it.id == intakeId } ?: return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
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
    val sent = SeenIntake(scheduledFor = slot, takenAt = takenAt.takeIf { status == IntakeStatus.taken }, skipped = status == IntakeStatus.skipped)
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
        RealIntakeMarkReceipt(WriteOutcome.Success, writeKey.raw, receipt, sent = sent)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
        val already = failure as? MedicationAlreadyTaken
        val err = already?.notice ?: IntakeWriteRefusal.explained(failure.asHLError())
        error = err
        if (err.shouldPersistToOutbox) {
            return RealIntakeMarkReceipt(WriteOutcome.Queued, writeKey.raw, mayHaveLanded = !err.neverLeftTheDevice, sent = sent)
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
        RealIntakeMarkReceipt(WriteOutcome.Success, writeKey.raw)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return RealIntakeMarkReceipt(WriteOutcome.Failed(HLError.Canceled))
        val err = failure.asHLError()
        error = err
        if (err.shouldPersistToOutbox) return RealIntakeMarkReceipt(WriteOutcome.Queued, writeKey.raw)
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

/** One at a time: the figure after the last mark is the one that counts. */
internal fun MedicationsStore.scheduleComplianceRefresh(`for`: String, sessionLease: AuthenticatedSessionLease) {
    complianceRefreshTask?.cancel()
    complianceRefreshTask = Task { refreshCardComplianceSnapshot(`for`, sessionLease) }
}

/** Without a connection nothing left. After a timeout or a failure of a proxy the server may have it all the same. */
internal val HLError.neverLeftTheDevice: Boolean
    get() = this == HLError.Offline || this == HLError.Network(HLError.Underlying.DnsFailure)

// MARK: - Undo

/**
 * The mark of a row is taken back like any other dose of this device: out of
 * the outbox, or the row it wrote is deleted. The server cannot be told "open
 * again", which 1.7.0 tried and was refused, with the dose standing on the
 * server and open on the page. A dose that was skipped before is skipped again.
 * When the server refuses, because somebody changed it since, the dose stands.
 */
internal suspend fun MedicationsStore.undoMarkOnOpenRow(snapshot: MedicationIntake, token: IntakeMarkUndo, sessionLease: AuthenticatedSessionLease) {
    val undoing = setOfNotNull(token.idempotencyKey)
    contract.undoingWriteKeys += undoing
    try {
        takeBackMark(snapshot, token, sessionLease)
    } finally {
        contract.undoingWriteKeys -= undoing
    }
}

private suspend fun MedicationsStore.takeBackMark(snapshot: MedicationIntake, token: IntakeMarkUndo, sessionLease: AuthenticatedSessionLease) {
    val rowID = token.serverRowID ?: snapshot.id
    val marked = todayIntakes.firstOrNull { it.id == rowID }
    // Taking the dose ended its snooze on the server. Taken back it is open and nothing more.
    val open = if (snapshot.status == IntakeStatus.snoozed) snapshot.copy(status = IntakeStatus.pending, snoozedUntil = null) else snapshot
    showTakenBack(rowID, open)
    val outcome = try {
        val reachedTheServer = repo.takeBackOwnDose(
            snapshot.medicationId, token.serverRowID, token.syncVersion, writeKey = token.idempotencyKey, sent = token.sent,
            mayHaveLanded = token.mayHaveLanded,
        )
        sessionLease.requireCurrent()
        error = null
        if (reachedTheServer) WriteOutcome.Success else WriteOutcome.Queued
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        val err = failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) {
            if (marked != null) todayIntakes = todayIntakes.map { if (it.id == open.id) marked else it }
            onIntakesDidChange?.invoke()
            explainIfChangedSinceSeen(err)
            return refreshCardComplianceSnapshot(snapshot.medicationId, sessionLease)
        }
        // The delete waits in the outbox. The dose is open meanwhile.
        WriteOutcome.Queued
    }
    if (open.status == IntakeStatus.skipped) {
        skipAgain(open, writeKey = token.idempotencyKey, sessionLease = sessionLease)
    } else {
        finishReopenedRow(open, outcome, writeKey = token.idempotencyKey, sessionLease = sessionLease)
    }
    refreshCardComplianceSnapshot(snapshot.medicationId, sessionLease)
}

/** The row that said so went with the dose. By the slot, so a dose taken elsewhere meanwhile stays. */
private suspend fun MedicationsStore.skipAgain(row: MedicationIntake, writeKey: String?, sessionLease: AuthenticatedSessionLease) {
    forgetOwnWrite(writeKey)
    try {
        repo.recordFromReminderReturningReceipt(medicationId = row.medicationId, scheduledFor = row.slot, status = IntakeStatus.skipped)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        error = (failure as? MedicationAlreadyTaken)?.notice ?: failure.asHLError()
        readTodayAfterRefusal()
        return
    }
    swr?.invalidate(listOf(todayIntakesKey) + intakeSiblingKeys)
    readTodayAfterDelete()
}

/** The open dose in the place of the mark. A dose the server gave a row of its own leaves the list. */
private fun MedicationsStore.showTakenBack(rowID: String, open: MedicationIntake) {
    val stoodBeside = rowID != open.id && todayIntakes.any { it.id == open.id }
    bumpMutationGeneration()
    todayIntakes = if (stoodBeside) {
        todayIntakes.filter { it.id != rowID }.map { if (it.id == open.id) open else it }
    } else {
        todayIntakes.map { if (it.id == rowID) open else it }
    }
    onIntakesDidChange?.invoke()
}

// omitted: OverTake, always, asShown, never: a take stands until the person marks that row, and the server is asked first
// omitted: keyIsOnRow: the undo of a skip on the server names the row itself
