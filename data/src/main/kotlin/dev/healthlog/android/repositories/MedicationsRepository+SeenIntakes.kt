package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationIntakeWireDTO
import dev.healthlog.android.models.PaginatedIntakeEnvelope
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

/**
 * A row of the history as the page showed it. A correction and a delete name a
 * row by its id, and the server then changes whatever the row holds by that
 * time: a dose taken on another phone meanwhile would go without a word. So the
 * app remembers what it showed, and a write that comes late goes out only while
 * the row still says the same. iOS sends it either way.
 */
@Serializable
data class SeenIntake(
    val scheduledFor: WireDate,
    val takenAt: WireDate? = null,
    val skipped: Boolean = false,
    val autoRecorded: Boolean? = null,
    /** Null from the ledger, which does not name it, and once a change of this device is on its way. */
    val syncVersion: Int? = null,
    val readAt: WireDate = HLClock.now(),
) {
    /** Somebody took this dose. One the server recorded by itself gives way to the person and does not count. */
    val holdsTake: Boolean
        get() = takenAt != null && !skipped && autoRecorded != true

    /** Seconds a page may be old and still count as what the server has, as for the doses of today. */
    internal fun isRecent(now: Instant = HLClock.now()): Boolean = abs(now.timeIntervalSince(readAt)) <= recent

    internal fun says(takenAt: Instant?, skipped: Boolean): Boolean = this.skipped == skipped && isSameMoment(this.takenAt, takenAt)

    /** The row after [patch], as this device shows it before the server has it. */
    internal fun applying(patch: IntakePatch): SeenIntake = copy(
        takenAt = when (val field = patch.takenAt) {
            is PatchField.Absent -> takenAt
            is PatchField.Null -> null
            is PatchField.Value -> field.value
        },
        skipped = patch.skipped ?: skipped,
        autoRecorded = null,
        syncVersion = null,
    )

    internal companion object {
        const val recent = 120.0

        /** The wire carries whole seconds, the server's rows also parts of one. */
        fun isSameMoment(lhs: Instant?, rhs: Instant?): Boolean =
            if (lhs == null || rhs == null) lhs == rhs else abs(lhs.timeIntervalSince(rhs)) < 1
    }
}

internal fun MedicationsRepository.remember(id: String, row: SeenIntake) {
    val before = seenIntakes[id]
    val version = row.syncVersion ?: before?.takeIf { it.says(row.takenAt, row.skipped) }?.syncVersion
    seenIntakes[id] = row.copy(syncVersion = version)
}

internal fun MedicationsRepository.remember(event: PaginatedIntakeEvent) =
    remember(event.id, SeenIntake(event.scheduledFor, event.takenAt, event.skipped, event.autoRecorded, event.syncVersion))

internal fun MedicationsRepository.remember(row: MedicationDoseHistoryRow) {
    val intake = row.intake ?: return
    remember(intake.id ?: return, SeenIntake(intake.scheduledFor, intake.takenAt, intake.skipped, intake.autoRecorded))
}

/** What a write answered is what the page shows from then on. A dose that moved to another slot has another row. */
internal fun MedicationsRepository.remember(written: MedicationIntakeWireDTO, insteadOf: String) {
    if (written.id != insteadOf) seenIntakes.remove(insteadOf)
    remember(written.id, SeenIntake(written.scheduledFor, written.takenAt, written.skipped, syncVersion = written.syncVersion))
}

/** A page of the history for the app itself. What a page of the app shows goes through `intakeHistory`, which remembers it. */
internal suspend fun MedicationsRepository.historyPage(medicationID: String, limit: Int, offset: Int = 0): PaginatedIntakeEnvelope = api.send(
    APIRequest.get<PaginatedIntakeEnvelope>(
        "/api/medications/$medicationID/intake",
        query = listOf("limit" to "$limit", "offset" to "$offset", "sortBy" to "scheduledFor", "sortDir" to "desc"),
    ),
)

/** The row as the server has it now, or null when it is gone. The newest come first, so past its time it cannot follow any more. */
private suspend fun MedicationsRepository.currentRow(medicationId: String, eventId: String, scheduledFor: Instant): PaginatedIntakeEvent? {
    var offset = 0
    while (true) {
        val events = historyPage(medicationId, limit = historyPageLimit, offset = offset).events
        events.firstOrNull { it.id == eventId }?.let { return it }
        if (events.size < historyPageLimit || events.last().scheduledFor < scheduledFor) return null
        offset += events.size
    }
}

private const val historyPageLimit = 200

/**
 * Whether a correction still means the row it was made for. False when the row
 * says already what the correction wanted: it landed, and only the answer was
 * lost. Throws when the row says something else.
 */
internal suspend fun MedicationsRepository.stillNeeds(patch: IntakePatch, medicationId: String, eventId: String, seen: SeenIntake): Boolean {
    val row = currentRow(medicationId, eventId, seen.scheduledFor)
    if (row != null && seen.says(row.takenAt, row.skipped)) return true
    val wanted = seen.applying(patch)
    if (row != null && wanted.says(row.takenAt, row.skipped) && !wanted.says(seen.takenAt, seen.skipped)) return false
    throw HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode)
}

/** The row a correction found done, in the form a write answers with. */
internal fun SeenIntake.asIntake(id: String, medicationId: String): MedicationIntake = MedicationIntake(
    id = id,
    medicationId = medicationId,
    scheduledAt = scheduledFor,
    takenAt = takenAt,
    status = when {
        skipped -> IntakeStatus.skipped
        takenAt != null -> IntakeStatus.taken
        else -> IntakeStatus.pending
    },
)

/**
 * Deletes a row only while it is what the person saw. [expected] goes to the
 * server, which checks it in one step. What a page saw is held against the row
 * once more when the version alone moved on, for nothing the page shows has
 * changed then; and where the server cannot check, before a [late] delete. One
 * that is late and names nothing but the row is not sent.
 */
internal suspend fun MedicationsRepository.deleteAsSeen(
    medicationId: String,
    eventId: String,
    expected: IntakeUndoPrecondition?,
    seen: SeenIntake?,
    late: Boolean,
    idempotencyKey: IdempotencyKey,
) {
    // Null when it is gone, which is what the person asked for.
    suspend fun rowSaying(shown: SeenIntake): PaginatedIntakeEvent? = currentRow(medicationId, eventId, shown.scheduledFor)
        ?.also { if (!shown.says(it.takenAt, it.skipped)) throw IntakeUndoPrecondition.changedSinceSeenNotice }

    if (late && expected == null && seen == null) throw IntakeUndoPrecondition.changedSinceSeenNotice
    val serverChecks = expected?.queryItems(capabilities = capabilityDefaults).orEmpty().isNotEmpty()
    if (late && !serverChecks) {
        if (seen != null) {
            rowSaying(seen) ?: return
        } else {
            val row = historyPage(medicationId, limit = historyPageLimit).events.firstOrNull { it.id == eventId } ?: return
            if (expected?.isMet(row.syncVersion, row.idempotencyKey) != true) throw IntakeUndoPrecondition.changedSinceSeenNotice
        }
    }
    try {
        deleteIntakeRequest(medicationId, eventId, expected, idempotencyKey)
    } catch (error: HLError) {
        if (seen == null || !IntakeUndoPrecondition.isChangedSinceSeen(error)) throw error
        val row = rowSaying(seen) ?: return
        deleteIntakeRequest(medicationId, eventId, IntakeUndoPrecondition.of(row.syncVersion, null), idempotencyKey)
    }
}

// MARK: - Taking an own dose back

/**
 * Undo of a dose that went out under [writeKey]. With the row the server
 * answered it is deleted, and no other one. Without an answer it is taken out of
 * the outbox; when it may have been sent all the same, its row is looked for by
 * the key. False when it never left this device.
 */
suspend fun MedicationsRepository.takeBackOwnDose(
    medicationId: String,
    rowID: String?,
    syncVersion: Int?,
    writeKey: String?,
    mayHaveLanded: Boolean = true,
): Boolean {
    if (rowID != null) {
        deleteIntake(medicationId, rowID, expected = IntakeUndoPrecondition.of(syncVersion, writeKey))
        return true
    }
    if (writeKey == null) return false
    val wasNeverSent = withdrawQueuedTake(writeKey)
    if (wasNeverSent && !mayHaveLanded) return false
    val idempotencyKey = IdempotencyKey()
    val op = OutboxQueue.Operation(
        kind = OutboxKind.deleteIntake,
        payload = OutboxQueue.Payloads.encode(
            OutboxQueue.Payloads.DeleteIntake(medicationId, eventId = "", expectedIdempotencyKey = writeKey),
        ),
        idempotencyKey = idempotencyKey.raw,
    )
    outbox.writeAhead(op) { deleteByKey(medicationId, writeKey, idempotencyKey) }
    return true
}

/** True when the row was still here and no pass had sent it. */
private suspend fun MedicationsRepository.withdrawQueuedTake(idempotencyKey: String): Boolean {
    val isTheDose = { op: OutboxQueue.Operation -> op.kind in takeKinds && op.idempotencyKey == idempotencyKey }
    repeat(withdrawAttempts) {
        val waiting = outbox.snapshot().firstOrNull(isTheDose)
        when (outbox.withdrawPending(matches = isTheDose)) {
            is PendingWithdrawal.Withdrawn -> return waiting?.lastAttemptAt == null
            is PendingWithdrawal.Absent -> return false
            // On its way this very moment. What became of it is known when that send ends.
            is PendingWithdrawal.GoingOut -> delay(withdrawPause)
        }
    }
    return false
}

private const val withdrawAttempts = 240
private const val withdrawPause = 250L

/** A dose whose row nobody here knows. When it never arrived there is nothing to delete. */
internal suspend fun MedicationsRepository.deleteByKey(medicationId: String, writeKey: String, idempotencyKey: IdempotencyKey) {
    val row = historyPage(medicationId, limit = historyPageLimit).events.firstOrNull { it.idempotencyKey == writeKey } ?: return
    deleteIntakeRequest(medicationId, row.id, IntakeUndoPrecondition.of(row.syncVersion, writeKey), idempotencyKey)
}
