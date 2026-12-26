package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import java.time.Instant
import java.util.UUID

/** Before the row goes: should the deleting fail, it is at least never sent again. */
suspend fun OutboxStore.markDelivered(id: UUID) = operations.markDelivered(id.toString())

/** One row this version cannot use. Kept, but out of the queue. False when none was waiting. */
suspend fun OutboxStore.markDeadLetter(id: UUID, lastError: String?, now: Instant): Boolean =
    operations.markDeadLetter(id.toString(), lastError?.take(OutboxStore.errorLength), now.toEpochMilli()) > 0

suspend fun OutboxStore.exists(id: UUID): Boolean = operations.count(id.toString()) > 0

/** The note of a row. Without one the replay reads it as never sent. */
suspend fun OutboxStore.setLastError(note: String?, id: UUID) = operations.setLastError(id.toString(), note)

/** What was lost: the kind and whose it was, nothing of what it held. */
data class OutboxUnreadableDiscard(val kindRaw: String, val ownerUserID: String?)

/** Deletes a row nobody can open any more, and remembers it so the person hears of it. */
internal suspend fun OutboxStore.discardUnreadable(row: OutboxOperation) {
    // A row the server has loses nothing.
    if (!row.delivered) unreadableDiscards += OutboxUnreadableDiscard(row.kindRaw, row.ownerUserID)
    operations.delete(row.id)
    HLLog.outbox.error("decrypt failed for a record, row deleted at snapshot boundary")
}

/** Told once, and only to the account whose rows they were. */
internal fun OutboxStore.takeUnreadableDiscards(ownedBy: String): List<OutboxUnreadableDiscard> {
    val owned = unreadableDiscards.filter { it.ownerUserID == ownedBy }
    unreadableDiscards.removeAll { it.ownerUserID == ownedBy }
    return owned
}
