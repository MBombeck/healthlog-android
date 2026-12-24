package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.PendingWithdrawal
import dev.healthlog.android.repositories.withdrawPending
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.MedicationTakeInstant
import dev.healthlog.android.stores.MedicationsStore.IntakeMarkUndo
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.coroutines.CancellationException

private val canceled = WriteOutcome.Failed(HLError.Canceled)

/** What the mark of a row of the server wrote. */
internal data class RealIntakeMarkReceipt(
    val outcome: WriteOutcome,
    /** Null when nothing was written: a second tap, or a row a reload took away. */
    val writeKey: String? = null,
    /** The answer of the server to a mark that landed. */
    val saved: MedicationIntake? = null,
)

/** Shown at once, taken back when the server refuses. */
internal suspend fun MedicationsStore.markRealIntake(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): RealIntakeMarkReceipt {
    val sessionLease = captureAuthenticatedSessionLease() ?: return RealIntakeMarkReceipt(canceled)
    if (!beginMark(intakeId)) return RealIntakeMarkReceipt(WriteOutcome.Success)
    try {
        // A reload took the row away meanwhile: nothing to do.
        val original = todayIntakes.firstOrNull { it.id == intakeId } ?: return RealIntakeMarkReceipt(WriteOutcome.Success)
        val resolvedTakenAt = MedicationsStore.quickMarkTakenAt(original, status, now, capabilities = contract.capabilityDefaults)
        bumpMutationGeneration()
        val marked = MedicationsStore.optimisticMarkRow(original, status, takenAt = resolvedTakenAt)
        todayIntakes = todayIntakes.map { if (it.id == intakeId) marked else it }
        onIntakesDidChange?.invoke()
        val writeKey = IdempotencyKey()
        return try {
            val saved = repo.record(intakeId, status, resolvedTakenAt, injectionSite, writeKey)
            sessionLease.requireCurrent()
            noteOwnMark(original, status, resolvedTakenAt, writeKey.raw, awaitsUpload = false)
            todayIntakes = todayIntakes.map { if (it.id == intakeId) saved else it }
            swr?.let {
                it.writeThrough(todayIntakesKey, todayIntakes)
                sessionLease.requireCurrent()
                it.invalidate(intakeSiblingKeys)
                sessionLease.requireCurrent()
            }
            onIntakesDidChange?.invoke()
            scheduleComplianceRefresh(`for` = original.medicationId, sessionLease = sessionLease)
            RealIntakeMarkReceipt(WriteOutcome.Success, writeKey = writeKey.raw, saved = saved)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (!authenticatedEffectIsCurrent(sessionLease)) return RealIntakeMarkReceipt(canceled)
            val already = failure as? MedicationAlreadyTaken
            val err = already?.notice ?: failure.asHLError()
            error = err
            if (err.shouldPersistToOutbox) {
                noteOwnMark(original, status, resolvedTakenAt, writeKey.raw, awaitsUpload = true)
                return RealIntakeMarkReceipt(WriteOutcome.Queued, writeKey = writeKey.raw)
            }
            settleRefusedMark(intakeId, original, already)
            RealIntakeMarkReceipt(WriteOutcome.Failed(err))
        }
    } finally {
        endMark(intakeId)
    }
}

/** The moment of the tap, or the planned time of a past open dose on a server that would file it outside the plan. */
internal fun MedicationsStore.Companion.quickMarkTakenAt(original: MedicationIntake, status: IntakeStatus, now: Instant, capabilities: UserDefaults): Instant =
    if (status != IntakeStatus.taken || original.status != IntakeStatus.pending) now else MedicationTakeInstant.takenAt(slot = original.scheduledAt, now = now, defaults = capabilities)

/** The row before the server has answered. */
internal fun MedicationsStore.Companion.optimisticMarkRow(original: MedicationIntake, status: IntakeStatus, takenAt: Instant) = MedicationIntake(
    id = original.id,
    medicationId = original.medicationId,
    scheduledAt = original.scheduledAt,
    takenAt = if (status == IntakeStatus.taken) takenAt else original.takenAt,
    status = status,
)

internal fun MedicationsStore.takeInstant(slot: Instant, now: Instant): Instant =
    MedicationTakeInstant.takenAt(slot = slot, now = now, defaults = contract.capabilityDefaults)

/** One at a time, and a sign-out ends it: only the last mark needs the number of its card. */
internal fun MedicationsStore.scheduleComplianceRefresh(`for`: String, sessionLease: AuthenticatedSessionLease) {
    complianceRefreshTask?.cancel()
    complianceRefreshTask = Task { refreshCardComplianceSnapshot(`for`, sessionLease) }
}

/** Whether the undo writes the state from before again. An open or missed row cannot be written, its mark is taken back. */
internal fun MedicationsStore.Companion.markUndoRePosts(prior: IntakeStatus): Boolean =
    prior == IntakeStatus.taken || prior == IntakeStatus.skipped || prior == IntakeStatus.snoozed

/**
 * Takes the mark of an open row back: out of the queue while it waits there,
 * else by deleting the row it wrote, which opens the slot again. A refusal
 * puts the mark back on the page.
 */
internal suspend fun MedicationsStore.undoMarkOnOpenRow(snapshot: MedicationIntake, token: IntakeMarkUndo, sessionLease: AuthenticatedSessionLease) {
    takeBackMarkOnOpenRow(snapshot, token, sessionLease)
    refreshCardComplianceSnapshot(snapshot.medicationId, sessionLease)
}

private suspend fun MedicationsStore.takeBackMarkOnOpenRow(snapshot: MedicationIntake, token: IntakeMarkUndo, sessionLease: AuthenticatedSessionLease) {
    val rowID = token.serverRowID ?: snapshot.id
    val marked = todayIntakes.firstOrNull { it.id == rowID }
    replaceTodayRow(id = rowID, with = snapshot)
    val key = token.ownWriteKey
    if (key != null && repo.withdrawQueuedTake(idempotencyKey = key) is PendingWithdrawal.Withdrawn) {
        // It never left the device.
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        finishReopenedRow(snapshot, WriteOutcome.Queued, writeKey = key, sessionLease = sessionLease)
        error = null
        return
    }
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    try {
        repo.deleteIntake(
            medicationId = snapshot.medicationId,
            eventId = rowID,
            expected = undoPrecondition(syncVersion = token.syncVersion, idempotencyKey = null),
        )
        sessionLease.requireCurrent()
        finishReopenedRow(snapshot, WriteOutcome.Success, writeKey = key, sessionLease = sessionLease)
        error = null
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        val err = failure.asHLError()
        if (err.shouldPersistToOutbox) {
            // The delete waits in the queue; the slot is open meanwhile.
            finishReopenedRow(snapshot, WriteOutcome.Queued, writeKey = key, sessionLease = sessionLease)
            return
        }
        if (marked != null) replaceTodayRow(id = snapshot.id, with = marked)
        error = err
        explainIfChangedSinceSeen(err)
    }
}

private fun MedicationsStore.replaceTodayRow(id: String, with: MedicationIntake) {
    if (todayIntakes.none { it.id == id }) return
    bumpMutationGeneration()
    todayIntakes = todayIntakes.map { if (it.id == id) with else it }
    onIntakesDidChange?.invoke()
}

/** A mark that has not left the device, by the key it waits under. One that may be on the server already is left alone. */
internal suspend fun MedicationsRepository.withdrawQueuedTake(idempotencyKey: String): PendingWithdrawal =
    outbox.withdrawPending(acceptingMaybeLanded = false) { it.kind == OutboxKind.takeMedication && it.idempotencyKey == idempotencyKey }
