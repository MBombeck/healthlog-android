package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// "Delete all cycle data" and what waits here. The server deletes for good and
// keeps no mark, so a waiting entry sent afterwards would write it all again.

internal val cycleKinds: Set<OutboxKind> =
    setOf(OutboxKind.logCycleDayLog, OutboxKind.updateCycleDayLog, OutboxKind.deleteCycleDayLog, OutboxKind.cyclePeriod)

/** One per queue. [defaults] keeps, per account, the moment of a wipe nobody knows the outcome of. */
internal class CycleWipeState(private val defaults: () -> UserDefaults) {
    /** One wipe at a time. */
    val turn = Mutex()

    /** From the question to the answer. Nothing of the cycle is sent meanwhile. */
    @Volatile
    var isRunning = false

    /** Entries on their way to the server right now. The wipe waits for them. */
    val sending = MutableStateFlow(emptySet<UUID>())

    fun unsettledSince(owner: String?): Instant? = defaults().string(key(owner))?.toLongOrNull()?.let(Instant::ofEpochMilli)

    fun note(owner: String?, moment: Instant?) = defaults().set(moment?.toEpochMilli()?.toString(), forKey = key(owner))

    private fun key(owner: String?) = "cycle.wipe.unsettled.${owner.orEmpty()}"
}

/**
 * Deletes on the server with [send], and what was noted before the wipe is
 * settled with it. Confirmed: those entries go. Refused, or never sent: they
 * stay and are sent. No answer, or the app ended in the middle: they are held
 * until a later wipe is confirmed or somebody calls [keepCycleEntriesAfterWipe].
 * What was noted after the wipe is sent in every case.
 */
internal suspend fun <Result> OutboxQueue.wipingCycle(send: suspend () -> Result): Result = cycleWipe.turn.withLock {
    withContext(isolation) {
        val owner = currentOwnerProvider()
        val earlier = cycleWipe.unsettledSince(owner)
        val moment = HLClock.now()
        cycleWipe.isRunning = true
        try {
            cycleWipe.sending.first { it.isEmpty() }
            // Before the request: the process may end while nobody has answered yet.
            cycleWipe.note(owner, moment)
            val result = send()
            withContext(NonCancellable) { if (dropCycleEntries(owner, moment)) cycleWipe.note(owner, null) }
            result
        } catch (error: HLError) {
            // An earlier one that nobody knows about stays unknown.
            if (error.saysNothingWasWiped) cycleWipe.note(owner, earlier)
            throw error
        } finally {
            cycleWipe.isRunning = false
            onTurnWaiting?.invoke()
        }
    }
}

/** False when one of them could not be removed. The mark then goes on holding it. */
private suspend fun OutboxQueue.dropCycleEntries(owner: String?, upTo: Instant): Boolean {
    val rows = (snapshot() + deadLetteredOperations()).filter { it.kind in cycleKinds && it.ownerUserID == owner && it.isFrom(upTo) }
    val removed = rows.count { tryOrNull { removeUnannounced(it.id) } != null }
    if (removed > 0) broadcast()
    if (removed < rows.size) HLLog.outbox.error("Outbox cycle wipe: ${rows.size - removed} row(s) could not be removed")
    return removed == rows.size
}

private fun OutboxQueue.Operation.isFrom(upTo: Instant): Boolean = createdAt.toEpochMilli() <= upTo.toEpochMilli()

/** The server answered no, or the request never left the phone. */
private val HLError.saysNothingWasWiped: Boolean
    get() = when (this) {
        is HLError.Server -> !fromElsewhere && status in 400..499 && status != 408
        is HLError.Network -> underlying == HLError.Underlying.DnsFailure || underlying == HLError.Underlying.SslPinning
        is HLError.ModuleDisabled, is HLError.RateLimited, is HLError.RefusedWithReason, is HLError.AccountDeletionPending,
        HLError.Unauthorized, HLError.Offline, HLError.ServerNotConfigured, HLError.MfaEnrollmentRequired,
        -> true
        else -> false
    }

/** Whether a wipe of the signed-in account is still without an answer. */
internal val OutboxQueue.isCycleWipeUnsettled: Boolean
    get() = !cycleWipe.isRunning && cycleWipe.unsettledSince(currentOwnerProvider()) != null

/** The person wants what waits to be sent all the same. */
internal suspend fun OutboxQueue.keepCycleEntriesAfterWipe() = withContext(isolation) {
    cycleWipe.note(currentOwnerProvider(), null)
    onTurnWaiting?.invoke()
}

/** Whether the row rests because of a wipe. */
internal fun OutboxQueue.isHeldByWipe(op: OutboxQueue.Operation): Boolean =
    op.kind in cycleKinds && (cycleWipe.isRunning || cycleWipe.unsettledSince(op.ownerUserID)?.let(op::isFrom) == true)

/** False while a wipe runs. Without a pause, so that a wipe either sees the entry or is seen by it. [endCycleSend] has to follow. */
internal fun OutboxQueue.beginCycleSend(op: OutboxQueue.Operation): Boolean {
    if (op.kind !in cycleKinds) return true
    if (cycleWipe.isRunning) return false
    cycleWipe.sending.value += op.id
    return true
}

internal fun OutboxQueue.endCycleSend(op: OutboxQueue.Operation) {
    cycleWipe.sending.value -= op.id
}
