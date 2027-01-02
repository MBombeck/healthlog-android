package dev.healthlog.android.repositories

import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs

/**
 * Sends a dose that was taken onto a slot that was skipped, or that the server
 * has booked as missed meanwhile. A server before 1.51 refuses the pin there
 * with the word it has for a slot that was taken, only without a time. The dose
 * was taken all the same: the skip is deleted in the version that was read, and
 * the dose goes out again with the key and the time it had.
 *
 * What cannot be settled now stays in the outbox. The app may end after the
 * delete: the next pass finds the slot free and sends the dose then.
 */
internal suspend fun <T> MedicationsRepository.sendingOverSkip(
    medicationId: String,
    slot: Instant?,
    idempotencyKey: IdempotencyKey,
    /** The key of the request. The one in the body is the dose and stays the same. */
    send: suspend (IdempotencyKey) -> T,
): T {
    try {
        return send(idempotencyKey)
    } catch (refusal: HLError) {
        if (slot == null || !(refusal.isSlotHeldBySkip || refusal.isSlotHeldByTake)) throw refusal
    }
    try {
        makeRoom(medicationId, slot, writeKey = idempotencyKey.raw)
        // Under the first key the server would only repeat its refusal.
        return send(IdempotencyKey())
    } catch (error: HLError) {
        // Not refused, not yet possible: the row moved on, or somebody skipped it once more. The next pass looks again.
        // Any other no is final, and the person hears of it now.
        throw if (error.isSlotHeldBySkip || error.saysRowMovedOn) HLError.IdempotencyReplayInFlight else error
    }
}

private val HLError.isSlotHeldBySkip: Boolean
    get() = this is HLError.Server && status == 422 && code == IntakeWriteRefusal.forceSlotOccupiedCode

/** The route of the form refuses the pin where a card hears "already taken". [makeRoom] says it with the dose it finds. */
private val HLError.isSlotHeldByTake: Boolean
    get() = this is HLError.Server && status == 422 && code == IntakeWriteRefusal.forceSlotHeldByTakeCode

private val HLError.saysRowMovedOn: Boolean
    get() = this is HLError.WriteConflictUnresolved || IntakeUndoPrecondition.isChangedSinceSeen(this)

private suspend fun MedicationsRepository.makeRoom(medicationId: String, slot: Instant, writeKey: String) {
    val holder = currentRow(medicationId, around = slot) {
        abs(it.scheduledFor.timeIntervalSince(slot)) < 60 && (it.skipped || it.takenAt != null)
    } ?: return
    if (!holder.skipped) {
        // An earlier send landed after all. The server knows it by the key in the body.
        if (holder.idempotencyKey == writeKey) return
        throw MedicationAlreadyTaken(holder.takenAt, source = holder.takenVia, slot = IntakeAnsweredSlot.Slot(slot))
    }
    val seen = SeenIntake(holder.scheduledFor, holder.takenAt, holder.skipped, holder.autoRecorded, holder.syncVersion)
    deleteAsSeen(medicationId, holder.id, IntakeUndoPrecondition.of(holder.syncVersion, idempotencyKey = null), seen, IdempotencyKey())
}
