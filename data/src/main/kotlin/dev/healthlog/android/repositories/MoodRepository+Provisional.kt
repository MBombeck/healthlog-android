package dev.healthlog.android.repositories

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

@Serializable
internal data class RestoreResponse(val restored: Int)

/** One to 200 ids. */
@Serializable
internal data class RestoreRequest(val ids: List<String>)

/** Brings deleted entries back as they were. Not kept for later: the caller says when it fails. */
suspend fun MoodRepository.restore(ids: List<String>): Int {
    val stored = ids.filter { !OutboxQueue.isProvisionalEntityID(it) }
    if (stored.isEmpty()) return 0
    val request = APIRequest.post<RestoreResponse, _>("/api/mood-entries/restore", RestoreRequest(stored.take(200)), idempotencyKey = IdempotencyKey())
    return api.send(request).restored.also { invalidateMoodCaches() }
}

/** Takes back a delete that has not left the device. */
internal suspend fun MoodRepository.withdrawQueuedDelete(id: String): PendingWithdrawal = outbox.withdrawPending { op ->
    op.kind == OutboxKind.deleteMood && tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.DeleteMood>(op.payload) }?.id == id
}

/** The entry is not on the server: its waiting write is taken back. */
internal suspend fun MoodRepository.deleteProvisional(localID: String) {
    when (outbox.withdrawPending(acceptingMaybeLanded = false) { isLog(it, of = localID) }) {
        is PendingWithdrawal.Withdrawn -> Unit
        // It is on its way right now. The delete waits for the id it gets.
        PendingWithdrawal.GoingOut -> {
            val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMood(localID))
            outbox.enqueueDependent(OutboxQueue.Operation(kind = OutboxKind.deleteMood, payload = payload), on = localID)
        }
        PendingWithdrawal.Absent -> outbox.landedServerID(forEntity = localID)?.let { delete(it) }
    }
}

/** The entry is not on the server: its waiting write is changed. */
internal suspend fun MoodRepository.updateProvisional(localID: String, patch: MoodEntryPatch): MoodEntry {
    val outcome = outbox.rewritePending(
        matches = { isLog(it, of = localID) },
        payload = { op ->
            val original = tryOrNull { OutboxQueue.Payloads.decode<MoodEntry>(op.payload) }
            original?.applyingCreatePatch(patch)?.let { OutboxQueue.Payloads.encode(it) }
        },
    )
    return when (outcome) {
        is PendingRewrite.Rewritten -> OutboxQueue.Payloads.decode<MoodEntry>(outcome.payload)
        PendingRewrite.Absent -> {
            val serverID = outbox.landedServerID(forEntity = localID)
                ?: throw HLError.Server(status = 404, code = "mood.notFound", message = "Not a stored mood entry")
            update(serverID, patch)
        }
        PendingRewrite.GoingOut -> {
            val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMood(localID, patch))
            outbox.enqueueDependent(OutboxQueue.Operation(kind = OutboxKind.updateMood, payload = payload), on = localID)
            val pending = outbox.snapshot().firstOrNull { isLog(it, of = localID) }
            val original = pending?.let { tryOrNull { OutboxQueue.Payloads.decode<MoodEntry>(it.payload) } }
            original?.applyingCreatePatch(patch) ?: throw HLError.Offline
        }
    }
}

/** By the id the row was stamped with, else by the entry in it. */
private fun isLog(op: OutboxQueue.Operation, of: String): Boolean {
    if (op.kind != OutboxKind.logMood) return false
    val entity = op.clientEntityId ?: tryOrNull { OutboxQueue.Payloads.decode<MoodEntry>(op.payload) }?.id
    return entity == of
}

/** What the waiting write says after an edit. Null when it cannot: scores of factors go only with an edit, never with a new entry. */
internal fun MoodEntry.applyingCreatePatch(patch: MoodEntryPatch): MoodEntry? {
    if (patch.ratedFactors != null) return null
    return MoodEntry(
        id = id,
        mood = patch.mood ?: mood,
        tags = patch.tags ?: tags,
        tagKeys = patch.tagKeys ?: tagKeys,
        moodLoggedAt = patch.moodLoggedAt ?: moodLoggedAt,
        source = source,
        note = patch.note ?: note,
        ratedFactors = ratedFactors,
        externalId = externalId,
    )
}
