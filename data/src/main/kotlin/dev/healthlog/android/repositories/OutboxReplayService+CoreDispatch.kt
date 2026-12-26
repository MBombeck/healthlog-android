package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

/** The whole queue waits for the server, or this row was tried a moment ago. One the server does not list the feature for waits for a server that knows it. */
internal fun OutboxReplayService.isOnHoldThisPass(op: OutboxQueue.Operation, now: Instant): Boolean {
    if (isRateLimitHeld(now)) return true
    if (op.requiredFeature?.let { isFeatureOpen(it) } == false) return true
    return op.lastAttemptAt?.let { now.timeIntervalSince(it) < pauseAfterAnAttempt(op) } ?: false
}

/**
 * Seconds. A row that used up its attempts goes on trying, only less often. iOS holds it back for good, and a dose
 * stood as taken on the phone while the server never heard of it.
 */
internal fun OutboxReplayService.pauseAfterAnAttempt(op: OutboxQueue.Operation): Double =
    if (op.attempts >= maxAttempts || op.lastError == DoseUnclear.note) maxOf(heldBackoff, attemptBackoff) else attemptBackoff

internal fun OutboxReplayService.isDelivered(op: OutboxQueue.Operation): Boolean = op.delivered || op.id in deliveredIDs

/** First what waits for this record learns its new id, then the row is marked, then it goes. */
internal suspend fun OutboxReplayService.onReplaySuccess(op: OutboxQueue.Operation, createdServerId: String?, generation: Long) {
    if (!isCurrentRun(generation)) return onSupersededDelivery(op, createdServerId)
    val optimisticId = op.ownProvisionalID
    if (createdServerId != null && optimisticId != null) {
        idRemap[optimisticId] = createdServerId
        // The write landed, but the queue does not know it yet. Tried again.
        tryOrNull { outbox.applyEntityRemap(from = optimisticId, to = createdServerId) }
            ?: throw HLError.Network(HLError.Underlying.Other("entity remap not persisted"))
    }
    deliveredIDs.add(op.id)
    if (tryOrNull { outbox.markDelivered(op.id) } == null) HLLog.outbox.error("Op ${op.kind.rawValue} delivered mark not persisted")
    HLLog.outbox.info("Op ${op.kind.rawValue} replayed")
    completeDelivery(op)
}

/** The pass that replaced this one owns the ids. Here the row only goes when nobody waits for one. */
internal suspend fun OutboxReplayService.onSupersededDelivery(op: OutboxQueue.Operation, createdServerId: String?) {
    if (createdServerId != null && op.ownProvisionalID != null) return onSuperseded(op)
    deliveredIDs.add(op.id)
    tryOrNull { outbox.markDelivered(op.id) }
    HLLog.outbox.notice("Op ${op.kind.rawValue} delivered to a superseded pass: removed, no remap")
    completeDelivery(op)
}

internal fun OutboxReplayService.onSuperseded(op: OutboxQueue.Operation) =
    HLLog.outbox.notice("Op ${op.kind.rawValue} answered a superseded pass: row left to the current one")

/** A failure leaves the marked row, and the next pass ends here again instead of on the wire. */
internal suspend fun OutboxReplayService.completeDelivery(op: OutboxQueue.Operation) {
    settleOwnDose(op, landed = true)
    outbox.dropSuperseded(by = op)
    if (tryOrNull { outbox.remove(op.id) } != null) {
        deliveredIDs.remove(op.id)
    } else {
        HLLog.outbox.warning("Op ${op.kind.rawValue} delivered, local removal outstanding")
    }
}

/** The row stays. Counted is only what was the write's own fault. */
internal suspend fun OutboxReplayService.onRetriableFailure(op: OutboxQueue.Operation, err: HLError, degraded: Boolean, now: Instant) {
    if (err.isAuthenticationHold) return onSessionTransition(op)
    if (err is HLError.RateLimited) return onRateLimited(op, err.retryAfter)
    if (err.isServerKeyMismatch) return onServerKeyMismatch(op)
    rerun.failedThisPass = true
    // It may have arrived before the answer was lost.
    val unconfirmed = OutboxReplayService.mayHaveLanded(err, op.kind)
    val note = if (unconfirmed) {
        OutboxReplayService.unconfirmedMarker(op, now)
    } else {
        OutboxReplayService.lastErrorKeepingUnconfirmed(op, LogSanitizer.redact(err.localizedDescription))
    }
    if (err.isTransientConnectivity) {
        tryOrNull { outbox.touchAttempt(op.id, lastError = note) }
        HLLog.outbox.warning("Op ${op.kind.rawValue} retriable (connectivity, unconfirmed $unconfirmed, attempt not counted)")
    } else if ((err is HLError.Server && err.fromElsewhere) || (err.is5xxOrRateLimited && (degraded || op.kind in takeKinds))) {
        // Nobody has looked at the write yet, and a dose is never given up for a fault of the server.
        tryOrNull { outbox.touchAttempt(op.id, lastError = note) }
        HLLog.outbox.warning("Op ${op.kind.rawValue} retriable (no answer about the write, attempt not counted)")
    } else {
        if (op.kind !in takeKinds) rerun.countedThisPass += op.id
        tryOrNull { outbox.incrementAttempts(op.id, lastError = note) }
        HLLog.outbox.warning("Op ${op.kind.rawValue} retriable")
    }
}

/** Every row that leaves here is named to the person. True when the row stays in the queue. */
internal suspend fun OutboxReplayService.onNonRetriable(op: OutboxQueue.Operation, error: Throwable, now: Instant): Boolean {
    if (error is MedicationAlreadyTaken) {
        onAlreadyTaken(op, error)
        return false
    }
    if (error is DoseUnclear) {
        tryOrNull { outbox.touchAttempt(op.id, lastError = OutboxReplayService.lastErrorKeepingUnconfirmed(op, DoseUnclear.note)) }
        HLLog.outbox.warning("Op ${op.kind.rawValue} may have been entered by hand meanwhile, neither sent nor dropped")
        return true
    }
    // The person deleted this entry in HealthLog, or keeps its metric out of the sync. Nobody's failure.
    if ((error as? HLError)?.isFinalSyncRefusal == true) {
        HLLog.outbox.info("Op ${op.kind.rawValue} deleted in HealthLog, row dropped")
        tryOrNull { outbox.remove(op.id) }
        settleOwnDose(op, landed = false)
        return false
    }
    if (OutboxReplayService.isSessionTransition(error)) {
        onSessionTransition(op)
        return true
    }
    if (error is HLError.Decoding) {
        onUnconfirmed(op, now)
        return true
    }
    val reason = OutboxReplayService.discardReason(error)
    if (!OutboxReplayService.refusalLosesNothing(op, error)) {
        retainAsDeadLetter(op, reason, lastError = LogSanitizer.redact(error.toString()), now = now)
        return false
    }
    HLLog.outbox.warning("Op ${op.kind.rawValue} dropped")
    tryOrNull { outbox.remove(op.id) }
    settleOwnDose(op, landed = false)
    publishDiscard(OutboxDiscardNotice(op.kind.rawValue, reason))
    return false
}

/** Kept, not sent: it fails before anything leaves the device. */
internal suspend fun OutboxReplayService.onUndecodablePayload(op: OutboxQueue.Operation, error: Exception, now: Instant) {
    HLLog.outbox.error("Op ${op.kind.rawValue} dead-lettered, payload unreadable")
    if (tryOrNull { outbox.markDeadLetter(op.id, lastError = LogSanitizer.redact(error.toString()), now = now) } == null) {
        HLLog.outbox.error("Outbox dead-letter mark failed")
    }
    settleOwnDose(op, landed = false)
    publishDiscard(OutboxDiscardNotice(op.kind.rawValue, OutboxDiscardNotice.Reason.payloadUnreadable))
}

internal fun OutboxReplayService.Companion.discardReason(error: Throwable): OutboxDiscardNotice.Reason = when {
    error is HLError.Decoding -> OutboxDiscardNotice.Reason.responseUnreadable
    error !is HLError || error is HLError.Unknown -> OutboxDiscardNotice.Reason.unroutable
    error.isMedicationIntakeNotTracked -> OutboxDiscardNotice.Reason.intakeNotTracked
    else -> OutboxDiscardNotice.Reason.serverRejected
}

internal val HLError.isTransientConnectivity: Boolean
    get() = this == HLError.Offline || this == HLError.Network(HLError.Underlying.Timeout) ||
        this == HLError.Network(HLError.Underlying.ConnectionLost) || this == HLError.Network(HLError.Underlying.DnsFailure)

internal val HLError.is5xxOrRateLimited: Boolean
    get() = (this is HLError.Server && (status in 500..599 || fromElsewhere)) || this is HLError.RateLimited

/** The days go through the bulk route, where the same day is the same row. */
internal suspend fun OutboxReplayService.dispatchCycle(op: OutboxQueue.Operation) {
    val repo = cycleRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: cycleRepo unwired")
    when (op.kind) {
        OutboxKind.logCycleDayLog -> repo.replayLogDayLog(decode<OutboxQueue.Payloads.LogCycleDayLog>(op).write, op.idempotencyKey)
        OutboxKind.updateCycleDayLog -> {
            val p = decode<OutboxQueue.Payloads.UpdateCycleDayLog>(op)
            repo.replayUpdateDayLog(p.id, p.patch, op.idempotencyKey)
        }
        OutboxKind.deleteCycleDayLog -> repo.replayDeleteDayLog(decode<OutboxQueue.Payloads.DeleteCycleDayLog>(op).id, op.idempotencyKey)
        OutboxKind.cyclePeriod -> repo.replayPeriod(decode<OutboxQueue.Payloads.CyclePeriod>(op).request, op.idempotencyKey)
        else -> Unit
    }
}

// omitted: dispatchWorkoutBatch, dispatchCoachAboutMe: each comes with its page
// omitted: dispatchTherapyLog: stands in OutboxReplayService+Measurements.kt
// inlined: remapKey: ownProvisionalID
