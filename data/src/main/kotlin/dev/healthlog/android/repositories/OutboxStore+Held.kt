package dev.healthlog.android.repositories

import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.fromRawValue
import java.util.UUID
import okio.ByteString.Companion.encodeUtf8

/** "Send again" for a row the replay holds back. The note about an unconfirmed send stays. */
internal suspend fun OutboxStore.rearm(id: UUID): Boolean {
    val row = operations.live().firstOrNull { it.id == id.toString() } ?: return false
    operations.resetAttempts(row.id)
    if (OutboxReplayService.unconfirmedSince(row.lastError) == null) operations.setLastError(row.id, note = null)
    return true
}

/**
 * A sign-in gives the rows of the account their attempts back. Rows with one of the [keepingMarkers] keep theirs, and
 * so does a dose that used them up: it is looked for on the server before it goes out, see [lookAfterTheWait].
 */
internal suspend fun OutboxStore.resetAttempts(ownedBy: String, keepingMarkers: List<String>): Int {
    val due = operations.live().filter { row ->
        val isHeldDose = row.attempts >= OutboxReplayService.defaultMaxAttempts && takeKinds.any { it.rawValue == row.kindRaw }
        row.attempts > 0 && !isHeldDose && row.ownerUserID == ownedBy && !row.delivered && !isKept(row, keepingMarkers)
    }
    due.forEach { operations.resetAttempts(it.id) }
    return due.size
}

/** Whether a marker keeps the row as it is. An unconfirmed row of a kind that may go out again at any age is only waiting (a dose, an edit). */
private fun isKept(row: OutboxOperation, markers: List<String>): Boolean {
    val note = row.lastError ?: return false
    if (markers.none { note.startsWith(it) }) return false
    if (OutboxReplayService.unconfirmedSince(note) == null) return true
    return OutboxKind.entries.fromRawValue(row.kindRaw)?.let { it !in resendSafeAtAnyAge } ?: true
}

/**
 * A new `Idempotency-Key`. For a dose the one in its body is the same, so it
 * changes with it: the server finds the dose by that one later.
 */
internal suspend fun OutboxStore.renewKey(op: OutboxQueue.Operation): OutboxQueue.Operation {
    val renewed = op.copy(
        idempotencyKey = IdempotencyKey().raw,
    ).let { if (op.kind in takeKinds) it.copy(payload = op.payload.utf8().replace("\"${op.idempotencyKey}\"", "\"${it.idempotencyKey}\"").encodeUtf8()) else it }
    operations.setKey(op.id.toString(), renewed.idempotencyKey)
    if (renewed.payload != op.payload) rewritePayload(op.id, renewed.payload)
    return renewed
}

/** Puts a row back as it stood. */
internal suspend fun OutboxStore.restore(op: OutboxQueue.Operation, isSetAside: Boolean) {
    if (exists(op.id)) return
    enqueue(op.id, op.kind.rawValue, op.payload, op.idempotencyKey, op.createdAt, op.attempts, op.ownerUserID, op.clientEntityId, op.lastError, isSetAside)
}

// omitted: requeueRetriableRowsOverBudget: heals rows of iOS 1.2; there was no such version here
