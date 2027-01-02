package dev.healthlog.android.repositories

import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

// **A take that may have landed is taken back on the server too.**
//
// "Taken" times out, "Undo" follows at once. The take waits in the outbox, and
// the server may already have it. Dropped from the queue only, it stayed taken
// on the server; left there, it went out again after the undo.
//
// The undo of such a mark is a write of its own (`undoUnansweredIntake`). It
// never sends the take again. It reads what the server has, finds the one intake
// this tap wrote by its key, and takes exactly that one back.

/**
 * One take or skip this device wrote: what its undo has to prove. Without an
 * answer ([isAnswered] is then false) the server may have it or not.
 */
@Serializable
data class UnansweredIntake(
    val medicationId: String,
    /** The key the mark went out under. The server keeps it on the row: here a dose always goes by its slot. */
    val writeKey: String,
    /** The row the server answered with. */
    val rowId: String? = null,
    /** The dose it answered; null for an extra one. */
    val slotAt: SlotDate? = null,
    /** When the dose was taken; null for a skip. */
    val takenAt: SlotDate? = null,
    val skipped: Boolean = false,
    /** The server answered the write, and with this version of the row. */
    val isAnswered: Boolean = false,
    val syncVersion: Int? = null,
    /** What the row said before, when the undo has to write that again; null deletes it. */
    val before: Before? = null,
) {
    /** [MedicationIntake] as far as an undo restores it. */
    @Serializable
    data class Before(
        val status: String,
        val takenAt: SlotDate? = null,
        val scheduledFor: SlotDate,
        val snoozedUntil: SlotDate? = null,
        /** The mark had set an injection site of its own. */
        val clearsSite: Boolean = false,
    ) {
        constructor(row: MedicationIntake, clearsSite: Boolean) :
            this(row.status.rawValue, row.takenAt, row.scheduledAt, row.snoozedUntil, clearsSite)

        /** The end of a snooze that has not run out. */
        internal fun runningSnooze(now: Instant = HLClock.now()): Instant? =
            snoozedUntil?.takeIf { status == IntakeStatus.snoozed.rawValue && it > now }
    }

    /** The server's answer to the write. */
    internal fun answered(rowId: String?, syncVersion: Int?): UnansweredIntake =
        copy(isAnswered = true, rowId = rowId ?: this.rowId, syncVersion = syncVersion)

    /** What the mark said, for a page that shows it. */
    internal val sent: SeenIntake
        get() = SeenIntake(scheduledFor = slotAt ?: takenAt ?: Instant.EPOCH, takenAt = takenAt, skipped = skipped)

    /** The dose as it orders writes. */
    internal val orderKeys: Set<String>
        get() = setOfNotNull(slotAt?.let { doseKey(medicationId, it) })

    /**
     * Whether [event] is what this mark wrote. A correction by the row keeps the
     * key, so the key alone does not say that the row is still that dose; a job
     * that only moves the version on changes nothing a person saw.
     */
    internal fun wrote(event: PaginatedIntakeEvent): Boolean =
        event.idempotencyKey == writeKey && event.skipped == skipped && SeenIntake.isSameMoment(takenAt, event.takenAt)

    companion object {
        internal fun doseKey(medicationId: String, slotAt: Instant): String =
            "dose:$medicationId|${(slotAt.toEpochMilli() / 60_000.0).roundToLong()}"
    }
}

/** The take or skip this row records or takes back; null for every other kind. */
internal val OutboxQueue.Operation.intakeMark: UnansweredIntake?
    get() = when (kind) {
        OutboxKind.undoUnansweredIntake -> tryOrNull { OutboxQueue.Payloads.decode<UnansweredIntake>(payload) }
        OutboxKind.logMedicationIntake -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.LogMedicationIntake>(payload) }?.let {
            UnansweredIntake(it.medicationId, idempotencyKey, slotAt = it.body.namedSlot, takenAt = it.body.takenAt, skipped = it.body.skipped)
        }
        OutboxKind.takeMedication -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.ReminderIntake>(payload).entry }?.let {
            UnansweredIntake(it.medicationId, idempotencyKey, slotAt = it.forceSlotInstant ?: it.scheduledFor, takenAt = it.takenAt, skipped = it.skipped)
        }
        else -> null
    }

/** What orders the writes of one dose: a take, its undo, a correction and the next take. */
internal val OutboxQueue.Operation.doseOrderKeys: Set<String>
    get() = when (kind) {
        OutboxKind.deleteIntake -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.DeleteIntake>(payload) }
            ?.let { row -> row.seen?.let { UnansweredIntake.doseKey(row.medicationId, it.scheduledFor) } }
        OutboxKind.updateIntake -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.UpdateIntake>(payload) }
            ?.let { row -> row.seen?.let { UnansweredIntake.doseKey(row.medicationId, it.scheduledFor) } }
        else -> return intakeMark?.orderKeys.orEmpty()
    }.let(::setOfNotNull)

/** Changes of a dose a take must not overtake: an undo, which deletes what it finds, or an edit, which writes the older state over it. */
internal val doseChangeKinds: Set<OutboxKind> = setOf(OutboxKind.undoUnansweredIntake, OutboxKind.deleteIntake, OutboxKind.updateIntake)

/** The rows a pass works through: a take or skip whose undo is in the queue is not sent again and holds nothing up; the undo withdraws it. */
internal fun List<OutboxQueue.Operation>.leavingOutTakenBack(): List<OutboxQueue.Operation> {
    val takenBack = filter { it.kind == OutboxKind.undoUnansweredIntake }.mapNotNull { it.intakeMark?.writeKey }.toSet()
    return if (takenBack.isEmpty()) this else filterNot { it.kind in takeKinds && it.idempotencyKey in takenBack }
}

/** Whether an earlier change of one of these doses still waits. */
internal suspend fun OutboxQueue.changeWaits(on: Set<String>): Boolean {
    if (on.isEmpty()) return false
    val user = currentOwnerProvider()
    return snapshot().any { op ->
        op.kind in doseChangeKinds && op.belongs(to = user) && op.doseOrderKeys.any { it in on } &&
            op.holdReason(OutboxReplayService.defaultMaxAttempts) == null
    }
}

/** What became of a mark that was taken back. */
enum class TakeBack {
    /** The server has taken it back. */
    done,

    /** It never left the device; nothing is sent. */
    neverSent,

    /** The server may have it: the undo waits in the outbox and goes out with the next pass. */
    queued,
}

/** Seconds the server may still be writing a mark whose answer was lost: it gives up on a request of its own after two minutes. */
internal const val unansweredSettleTime = 3.0 * 60

/** Whether the server refuses a correction of a row that changed since the version it names. An older one drops the field and writes unchecked. */
internal val MedicationsRepository.serverChecksEdits: Boolean
    get() = MedicationCapabilities.isOpen(MedicationCapability.editPrecondition, capabilityDefaults)

/**
 * **The one undo of a take or skip.** An answered mark goes back at once:
 * deleted where the dose was open before, or written back to what the row said.
 * Everything else goes through [takeBack], which reads first.
 */
suspend fun MedicationsRepository.undo(mark: UnansweredIntake): TakeBack {
    val rowId = mark.rowId
    if (!mark.isAnswered || rowId == null) return takeBack(mark)
    if (mark.before == null) {
        deleteIntake(mark.medicationId, rowId, shown = mark.sent, expected = IntakeUndoPrecondition.of(mark.syncVersion, mark.writeKey))
        return TakeBack.done
    }
    if (mark.syncVersion == null || !serverChecksEdits) return takeBack(mark)
    // Stored first like every write, and sent at once: the page shows the dose as it was already.
    val op = OutboxQueue.Operation(kind = OutboxKind.undoUnansweredIntake, payload = OutboxQueue.Payloads.encode(mark))
    outbox.writeAhead(op) { restore(mark, mark.before, rowId, mark.syncVersion, op.idempotencyKey, HLClock.now()) }
    return TakeBack.done
}

/**
 * The row as it was before the mark: its state, the time of the take and its
 * slot. The amount and who recorded it stay on the row through every mark.
 */
private fun restoring(before: UnansweredIntake.Before, expecting: Int?): IntakePatch = IntakePatch(
    status = before.status,
    skipped = before.status == IntakeStatus.skipped.rawValue,
    takenAt = before.takenAt?.takeIf { before.status == IntakeStatus.taken.rawValue }?.let { PatchField.Value(it) } ?: PatchField.Null,
    injectionSite = if (before.clearsSite) PatchField.Null else PatchField.Absent,
    scheduledFor = before.scheduledFor,
    expectedSyncVersion = expecting,
)

private suspend fun MedicationsRepository.restore(
    mark: UnansweredIntake,
    before: UnansweredIntake.Before,
    rowId: String,
    version: Int?,
    idempotencyKey: String,
    now: Instant,
) {
    val restored = try {
        putIntake(mark.medicationId, rowId, restoring(before, expecting = version), IdempotencyKey("$idempotencyKey.v$version"))
    } catch (error: HLError) {
        if (!IntakeUndoPrecondition.isChangedSinceSeen(error)) throw error
        // A job of the server moves the version on and changes nothing. Anybody else's change stands.
        val current = recordedIntake(mark) ?: throw error
        if (current.syncVersion == version) throw error
        putIntake(mark.medicationId, current.id, restoring(before, expecting = current.syncVersion), IdempotencyKey("$idempotencyKey.v${current.syncVersion}"))
    }
    val until = before.runningSnooze(now) ?: return
    // The dose is open again, which is what matters. This phone still rings by its own note when the server does not get this one.
    tryOrNull {
        postIntake(
            MedicationsRepository.IntakeUpdate(restored.id, IntakeStatus.snoozed.rawValue, takenAt = now, snoozedUntil = until),
            IdempotencyKey("$idempotencyKey.snooze"),
        )
    }
}

/**
 * Takes back a mark without an answer. The undo is stored first, then the mark
 * is withdrawn: after a crash in between the pass leaves the mark to its undo
 * ([leavingOutTakenBack]) and never sends it again.
 */
internal suspend fun MedicationsRepository.takeBack(mark: UnansweredIntake): TakeBack {
    val undo = OutboxQueue.Operation(kind = OutboxKind.undoUnansweredIntake, payload = OutboxQueue.Payloads.encode(mark))
    try {
        outbox.enqueue(undo)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        throw HLError.NotPersisted(error.toString())
    }
    if (withdrawQueuedTake(mark.writeKey) == PendingWithdrawal.Withdrawn(mayHaveLanded = false)) {
        // Left behind, it would find nothing to delete.
        tryOrNull { outbox.remove(undo.id) }
        return TakeBack.neverSent
    }
    outbox.requestReplay()
    return TakeBack.queued
}

/** Withdraws a queued mark, found by the key it was queued under. */
private suspend fun MedicationsRepository.withdrawQueuedTake(idempotencyKey: String): PendingWithdrawal =
    outbox.withdrawPending { it.kind in takeKinds && it.idempotencyKey == idempotencyKey }

/** The outbox's turn. Nothing here writes a take, at any age. */
internal suspend fun MedicationsRepository.replayTakeBack(mark: UnansweredIntake, queuedAt: Instant, idempotencyKey: String, now: Instant) {
    when (val withdrawal = withdrawQueuedTake(mark.writeKey)) {
        is PendingWithdrawal.Withdrawn -> if (!withdrawal.mayHaveLanded) return
        is PendingWithdrawal.GoingOut -> throw HLError.Network(HLError.Underlying.Timeout)
        is PendingWithdrawal.Absent -> Unit
    }
    val event = recordedIntake(mark)
    if (event == null) {
        // Its answer was lost, not necessarily the write: ask once more when the server must be through with it.
        if (!mark.isAnswered && now.timeIntervalSince(queuedAt) < unansweredSettleTime) throw HLError.Network(HLError.Underlying.Timeout)
        // Never arrived, or somebody else's state stands; the next read shows it.
        swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
        return
    }
    try {
        // The server answers a repeated key with its first answer for 24 hours, a refusal too, so a newer version asks something new.
        // Filed on another slot than its own, or on none, it goes: the row it was meant for never changed.
        val isOnItsRow = mark.before?.scheduledFor == event.scheduledFor
        if (mark.before != null && isOnItsRow && serverChecksEdits) {
            restore(mark, mark.before, event.id, event.syncVersion, idempotencyKey, now)
        } else {
            // Without the check the row could be written over a dose somebody recorded this very moment. Open again is never wrong.
            deleteIntakeRequest(
                mark.medicationId, event.id, IntakeUndoPrecondition.of(event.syncVersion, mark.writeKey), IdempotencyKey("$idempotencyKey.v${event.syncVersion}"),
            )
        }
    } catch (error: HLError) {
        when {
            // Gone meanwhile.
            error is HLError.Server && error.refuses(404) -> Unit
            // Changed between the read and the write: the next pass looks again and leaves it alone if it is someone else's now.
            IntakeUndoPrecondition.isChangedSinceSeen(error) -> throw HLError.Network(HLError.Underlying.Timeout)
            else -> throw error
        }
    }
    swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
}

/** The live intake [mark] wrote, or null. */
private suspend fun MedicationsRepository.recordedIntake(mark: UnansweredIntake): PaginatedIntakeEvent? = try {
    currentRow(mark.medicationId, around = mark.sent.scheduledFor, matches = mark::wrote)
} catch (error: HLError.Server) {
    // The medication is gone, and its intakes with it.
    if (error.refuses(404)) null else throw error
}

/** The queued take or skip of this dose, the newest one. One without a slot is known by its [writeKey] alone. */
internal suspend fun MedicationsRepository.waitingMark(medicationId: String, slotAt: Instant, writeKey: String? = null): UnansweredIntake? = withContext(isolation) {
    val key = UnansweredIntake.doseKey(medicationId, slotAt)
    outbox.snapshot().lastOrNull { it.kind in takeKinds && !it.delivered && (key in it.doseOrderKeys || it.idempotencyKey == writeKey) }?.intakeMark
}

// omitted: keyIsOnRow, ownProof: a dose goes by its slot on every server here, and that route keeps the key on the row
// omitted: serverKeepsStatusKeys: no dose is written by its row here, see above
// inlined: /api/medications/: currentRow reads the intakes
// inlined: undoWaits, waits: changeWaits, one question for a take that is always written by its slot
// inlined: snoozeAgain: restore
// inlined: isInstant: SeenIntake.isSameMoment
// omitted: CodingKeys: `SlotDate` keeps the parts of a second
