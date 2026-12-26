package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** One pass over the queue. A second call while one runs is caught up on when that one ends. */
suspend fun OutboxReplayService.runOnce() = withContext(isolation) {
    // Someone from outside asked: the passes of its own may start counting again.
    rerun.streak = 0
    runGuardedPass()
}

internal suspend fun OutboxReplayService.runGuardedPass() {
    var again = true
    while (again) {
        val generation = beginRun()
        if (generation == null) {
            // What this call had to add is picked up when the running pass ends.
            rerun.triggerTurnedAway = true
            return
        }
        rerun.triggerTurnedAway = false
        rerun.failedThisPass = false
        rerun.countedThisPass.clear()
        val startedAt = clock()
        var ownedTheGuard = false
        try {
            // Without a session every row would only meet a 401.
            if (sessionGate?.admitsPass?.invoke() != false) {
                runPass(generation)
            } else {
                HLLog.outbox.info("Outbox replay without a session, pass left out")
            }
        } finally {
            withContext(NonCancellable) {
                ownedTheGuard = isCurrentRun(generation)
                endRun(generation, startedAt)
            }
        }
        again = ownedTheGuard && rerun.triggerTurnedAway
    }
    publishSettledDoses()
}

private suspend fun OutboxReplayService.runPass(generation: Long) {
    runPhase = "snapshot"
    val snapshot = rowsForPass(clock())
    reportUnreadableRows()
    if (snapshot.isEmpty()) return
    HLLog.outbox.info("Outbox replay starts (${snapshot.size} operations)")
    runPhase = "server health probe"
    val degraded = serverHealthDegraded?.invoke() ?: false
    val now = clock()
    idRemap.clear()
    // Records whose earlier write failed or rests in this pass. The later ones
    // wait, or an edit would arrive before what it edits, or before an older one.
    val blockedEntities = mutableSetOf<String>()
    // Creations that have not landed. A row that names one waits for it, whatever keeps it back.
    val waitingCreates = snapshot.mapNotNull { it.ownProvisionalID }.toMutableSet()
    for (stored in snapshot.leavingOutTakenBack()) {
        // The watchdog started another pass: this one sends nothing more.
        if (!isCurrentRun(generation)) break
        // The snapshot is older than the creations that landed in this pass.
        val op = stored.retargeted(landed = idRemap)
        // Read again for every row: someone else may sign in during a long pass.
        val currentUser = currentUserProvider()
        val quarantine = op.quarantineReason(currentUserID = currentUser)
        if (quarantine != null) {
            HLLog.outbox.warning("Op ${op.kind.rawValue} quarantined (${quarantine.name}), retained, not transmitted")
            continue
        }
        if (op.ownerUserID != null && op.ownerUserID != currentUser) {
            HLLog.outbox.warning("Op ${op.kind.rawValue} owner-mismatch, retained for its owner, not transmitted")
            continue
        }
        val keepsItsTurn = keepsItsTurn(op, now)
        if (holdsThisPass(op, now)) {
            if (keepsItsTurn) blockedEntities += op.orderKeys
            continue
        }
        if (op.orderKeys.any { it in blockedEntities } || op.waitsBehind(waitingCreates)) {
            blockedEntities += op.orderKeys
            continue
        }
        try {
            runPhase = "dispatch ${op.kind.rawValue}"
            noteSend(op, now)
            val createdServerId = pausingOnRateLimit(op, passStartedAt = now) { dispatchBoundToOwner(op) }
            onReplaySuccess(op, createdServerId, generation)
            waitingCreates -= setOfNotNull(op.ownProvisionalID)
        } catch (cancellation: CancellationException) {
            onInterrupted(op)
            throw cancellation
        } catch (error: Exception) {
            when {
                OutboxReplayService.isInterruption(error) -> return onInterrupted(op)
                !isCurrentRun(generation) -> return onSuperseded(op)
                error is HLError && error.shouldPersistToOutbox -> {
                    blockedEntities += op.orderKeys
                    onRetriableFailure(op, error, degraded, now)
                }
                error is OutboxReplayService.UndecodablePayload -> onUndecodablePayload(op, error, now)
                else -> {
                    val held = holdingDependents(op, afterNonRetriable = error, now = now)
                    blockedEntities += held
                    // Refused for good: there is nothing left to wait for.
                    if (held.isEmpty()) waitingCreates -= setOfNotNull(op.ownProvisionalID)
                }
            }
        }
    }
    finishPass(generation, now)
    armRerunIfWaiting(after = snapshot, currentUser = currentUserProvider(), generation = generation)
}
