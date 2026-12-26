package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import kotlinx.coroutines.withContext
import okio.ByteString

/** What became of a waiting row someone wants back. */
sealed interface PendingWithdrawal {
    /** The row is gone. [mayHaveLanded]: it was sent once and no answer came. */
    data class Withdrawn(val mayHaveLanded: Boolean) : PendingWithdrawal
    data object GoingOut : PendingWithdrawal
    data object Absent : PendingWithdrawal
}

sealed interface PendingRewrite {
    data class Rewritten(val payload: ByteString) : PendingRewrite
    data object GoingOut : PendingRewrite
    data object Absent : PendingRewrite
}

/** Only this device knows the record so far. */
fun OutboxQueue.Companion.isProvisionalEntityID(id: String): Boolean = id.startsWith("local-") || id.startsWith("optimistic-")

/** Takes back the oldest waiting row [matches] accepts, unless it is being sent. */
suspend fun OutboxQueue.withdrawPending(
    acceptingMaybeLanded: Boolean = true,
    matches: (OutboxQueue.Operation) -> Boolean,
): PendingWithdrawal = withContext(isolation) {
    val op = pending(matches) ?: return@withContext PendingWithdrawal.Absent
    // A change of a record only this phone knows never landed: no route of the server takes that id.
    val isOnPhoneRecord = op.ownProvisionalID == null && op.clientEntityId?.let { OutboxQueue.isProvisionalEntityID(it) } == true
    val mayHaveLanded = !isOnPhoneRecord && OutboxReplayService.unconfirmedSince(op.lastError) != null
    if (mayHaveLanded && !acceptingMaybeLanded) return@withContext PendingWithdrawal.GoingOut
    if (!claim(op.id)) return@withContext PendingWithdrawal.GoingOut
    try {
        if (!resolvedStore().exists(op.id)) return@withContext PendingWithdrawal.Absent
        resolvedStore().delete(op.id)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        HLLog.outbox.error("Outbox withdraw failed")
        return@withContext PendingWithdrawal.GoingOut
    } finally {
        liveSendIDs.remove(op.id)
    }
    broadcast()
    PendingWithdrawal.Withdrawn(mayHaveLanded)
}

/** The oldest row [matches] accepts, waiting or set aside unconfirmed: that one can still go out, so a change of its record must find it. */
private suspend fun OutboxQueue.pending(matches: (OutboxQueue.Operation) -> Boolean): OutboxQueue.Operation? =
    snapshot().firstOrNull { !it.delivered && matches(it) } ?: unconfirmedSetAside(currentOwnerProvider()).firstOrNull(matches)

/** Changes a waiting row in place. Never one that may be on the server: it would land a second time. */
suspend fun OutboxQueue.rewritePending(
    matches: (OutboxQueue.Operation) -> Boolean,
    payload: (OutboxQueue.Operation) -> ByteString?,
): PendingRewrite = withContext(isolation) {
    val op = pending(matches) ?: return@withContext PendingRewrite.Absent
    if (OutboxReplayService.unconfirmedSince(op.lastError) != null) return@withContext PendingRewrite.GoingOut
    val rewritten = payload(op) ?: return@withContext PendingRewrite.GoingOut
    if (!claim(op.id)) return@withContext PendingRewrite.GoingOut
    try {
        if (!resolvedStore().replacePayload(op.id, rewritten)) return@withContext PendingRewrite.Absent
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        HLLog.outbox.error("Outbox rewrite failed")
        return@withContext PendingRewrite.GoingOut
    } finally {
        liveSendIDs.remove(op.id)
    }
    broadcast()
    PendingRewrite.Rewritten(rewritten)
}

/** False when someone else holds the row or it is gone. The replay then leaves it. */
internal suspend fun OutboxQueue.beginReplaySend(op: OutboxQueue.Operation): Boolean = withContext(isolation) {
    if (op.id in liveSendIDs || isHeldByWipe(op) || !replaySendIDs.add(op.id)) return@withContext false
    beginCycleSend(op)
    if (tryOrNull { resolvedStore().exists(op.id) } == false) {
        endReplaySend(op)
        return@withContext false
    }
    true
}

/** Whether the first send of the row runs in this process. */
internal suspend fun OutboxQueue.isSending(id: UUID): Boolean = withContext(isolation) { id in liveSendIDs }

internal suspend fun OutboxQueue.endReplaySend(op: OutboxQueue.Operation) = withContext(isolation) {
    replaySendIDs.remove(op.id)
    endCycleSend(op)
}

suspend fun OutboxQueue.landedServerID(forEntity: String): String? = withContext(isolation) { landedEntityIDs[forEntity] }

/** A write about a record whose creation is on its way right now. */
suspend fun OutboxQueue.enqueueDependent(op: OutboxQueue.Operation, on: String) = withContext(isolation) {
    enqueue(op.copy(clientEntityId = on))
    landedEntityIDs[on]?.let { serverID ->
        tryOrNull { applyEntityRemap(from = on, to = serverID) }
        requestReplay()
    }
}

private fun OutboxQueue.claim(id: UUID): Boolean = id !in replaySendIDs && liveSendIDs.add(id)

// inlined: landedPeerID: landedDiastolicID, beside the correction of a blood pressure in MeasurementsRepository+Provisional.kt
