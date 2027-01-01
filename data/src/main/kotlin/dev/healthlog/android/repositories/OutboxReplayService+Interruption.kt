package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

/** The server remembers a key for 24 hours. One hour is left for clocks that differ. Seconds. */
internal val OutboxReplayService.Companion.unconfirmedResendWindow: Double
    get() = 23.0 * 3600

/** A note that begins so holds the second in which the first send stayed without an answer. */
internal val OutboxReplayService.Companion.unconfirmedPrefix: String
    get() = "unconfirmed:since="

/** The server knows these by an id of their own, so they may come twice at any age. */
internal val OutboxReplayService.Companion.externalIdDedupedKinds: Set<OutboxKind>
    get() = setOf(
        OutboxKind.syncHealthKitSample, OutboxKind.uploadWorkoutBatch, OutboxKind.deleteHealthKitSamples,
        OutboxKind.uploadAppleHealthSymptoms, OutboxKind.deleteAppleHealthRecords,
    )

/** Kinds whose undo has to know whether the server may have the write. The row says so before every send, so the end of the process cannot lose it. */
internal val OutboxReplayService.Companion.sendNotedKinds: Set<OutboxKind>
    get() = takeKinds + setOf(OutboxKind.updateMedication, OutboxKind.deleteMedication)

/** Changes that can be queued on a reading or a mood before it lands. */
internal val OutboxReplayService.Companion.instantKeyedDependentKinds: Set<OutboxKind>
    get() = setOf(OutboxKind.updateMeasurement, OutboxKind.deleteMeasurement, OutboxKind.updateMood, OutboxKind.deleteMood)

/** A refusal of these loses nothing. */
internal val OutboxReplayService.Companion.deleteKinds: Set<OutboxKind>
    get() = setOf(
        OutboxKind.deleteMeasurement, OutboxKind.bulkDeleteMeasurements, OutboxKind.deleteMood, OutboxKind.deleteMedication,
        OutboxKind.deleteIntake, OutboxKind.undoUnansweredIntake, OutboxKind.deleteMedicationSideEffect, OutboxKind.deleteMedicationInventory,
        OutboxKind.deleteCycleDayLog, OutboxKind.deleteLab, OutboxKind.deleteBiomarker, OutboxKind.deleteIllnessEpisode,
        OutboxKind.deleteAllergy, OutboxKind.deleteFamilyHistory, OutboxKind.deleteCustomMetric,
        OutboxKind.deleteCustomMetricEntry, OutboxKind.deleteHealthKitSamples, OutboxKind.deleteAppleHealthRecords,
    )

/** "Stopped", not "no". A cancellation of the pass itself never gets here. */
internal fun OutboxReplayService.Companion.isInterruption(error: Throwable): Boolean =
    error == HLError.Canceled || error == HLError.ServerNotConfigured || error == HLError.Network(HLError.Underlying.WriteCancelled)

internal fun OutboxReplayService.onInterrupted(op: OutboxQueue.Operation) =
    HLLog.outbox.info("Op ${op.kind.rawValue} interrupted, row untouched, pass ends")

/** Also names the record whose other writes have to wait, while this row stays. */
internal suspend fun OutboxReplayService.holdingDependents(op: OutboxQueue.Operation, afterNonRetriable: Throwable, now: Instant): Set<String> {
    val stays = onNonRetriable(op, error = afterNonRetriable, now = now)
    return if (stays) op.orderKeys else emptySet()
}

internal fun OutboxReplayService.Companion.unconfirmedSince(lastError: String?): Instant? {
    if (lastError?.startsWith(unconfirmedPrefix) != true) return null
    return lastError.removePrefix(unconfirmedPrefix).substringBefore(' ').toDoubleOrNull()?.let { Instant.ofEpochSecond(it.toLong()) }
}

/** The server may have it and has forgotten its key. */
private fun isPastResendWindow(op: OutboxQueue.Operation, now: Instant): Boolean {
    // What the server folds and what changes an existing record is never held to it: a dose that timed out for a day would stand as not taken.
    if (op.kind in resendSafeAtAnyAge) return false
    val since = OutboxReplayService.unconfirmedSince(op.lastError) ?: return false
    return now.timeIntervalSince(since) >= OutboxReplayService.unconfirmedResendWindow
}

/**
 * Whether a row that rests still goes out by itself: its first send runs, or it
 * sits in a pause between two attempts. One the server has, one that is given
 * up and one that is gone keep nobody waiting.
 */
internal suspend fun OutboxReplayService.keepsItsTurn(op: OutboxQueue.Operation, now: Instant): Boolean {
    if (outbox.isSending(op.id)) return true
    // Nobody knows when the wipe is settled. A later entry does not wait for it.
    if (outbox.isHeldByWipe(op)) return false
    return !isDelivered(op) && op.holdReason(maxAttempts) == null && !isPastResendWindow(op, now) && outbox.isReplayable(op.id)
}

/** The gate before a send. Also ends rows the server has, and those whose window is over. */
internal suspend fun OutboxReplayService.holdsThisPass(op: OutboxQueue.Operation, now: Instant): Boolean {
    if (!outbox.isReplayable(op.id)) return true
    if (isDelivered(op)) {
        completeDelivery(op)
        return true
    }
    if (outbox.isHeldByWipe(op)) return true
    if (isPastResendWindow(op, now)) {
        retainAsDeadLetter(op, OutboxDiscardNotice.Reason.responseUnreadable, lastError = op.lastError, now = now)
        return true
    }
    return isOnHoldThisPass(op, now)
}

/** A 2xx nobody can read: the row stays and remembers since when. */
internal suspend fun OutboxReplayService.onUnconfirmed(op: OutboxQueue.Operation, now: Instant) {
    tryOrNull { outbox.incrementAttempts(op.id, lastError = OutboxReplayService.unconfirmedMarker(op, now)) }
    HLLog.outbox.warning("Op ${op.kind.rawValue} sent, unconfirmed, kept for a re-send under its key")
}

internal fun OutboxReplayService.Companion.unconfirmedMarker(op: OutboxQueue.Operation, now: Instant): String =
    "$unconfirmedPrefix${(unconfirmedSince(op.lastError) ?: now).epochSecond}"

/** Before the send of a row of [sendNotedKinds]. A send that surely never left the device writes its own reason over it. */
internal suspend fun OutboxReplayService.noteSend(op: OutboxQueue.Operation, now: Instant) {
    if (op.kind !in OutboxReplayService.sendNotedKinds || OutboxReplayService.unconfirmedSince(op.lastError) != null) return
    outbox.setLastError(OutboxReplayService.unconfirmedMarker(op, now), op.id)
}

/** The request went out and no answer came. Without any connection it cannot have arrived. */
internal fun OutboxReplayService.Companion.mayHaveLanded(error: HLError, kind: OutboxKind): Boolean {
    if (kind in externalIdDedupedKinds) return false
    // The server commits an intake or a changed medication first and does the rest of its work after; a 502 comes from the proxy in between.
    if (kind in sendNotedKinds && error is HLError.Server && error.status in 500..599) return true
    return error == HLError.Network(HLError.Underlying.Timeout) || error == HLError.Network(HLError.Underlying.ConnectionLost)
}

/** The mark stays, or a later timeout would open the window anew. */
internal fun OutboxReplayService.Companion.lastErrorKeepingUnconfirmed(op: OutboxQueue.Operation, sanitized: String): String =
    if (unconfirmedSince(op.lastError) != null) op.lastError ?: sanitized else sanitized

internal fun OutboxReplayService.Companion.refusalLosesNothing(op: OutboxQueue.Operation, error: Throwable): Boolean =
    // The dose says something newer, and no repeat of this key changes that.
    op.kind in deleteKinds || (op.kind in doseKinds && IntakeUndoPrecondition.isChangedSinceSeen(error)) ||
        // The question is gone or its visit is over: nothing to tick any more.
        (op.kind == OutboxKind.tickVisitQuestion && error is HLError.Server)

/** Out of the queue and never sent again, but kept and counted. */
internal suspend fun OutboxReplayService.retainAsDeadLetter(
    op: OutboxQueue.Operation,
    reason: OutboxDiscardNotice.Reason,
    lastError: String?,
    now: Instant,
) {
    HLLog.outbox.error("Op ${op.kind.rawValue} dead-lettered (${reason.rawValue}), retained")
    if (tryOrNull { outbox.markDeadLetter(op.id, lastError, now) } == null) HLLog.outbox.error("Outbox dead-letter mark failed")
    settleOwnDose(op, landed = false)
    publishDiscard(OutboxDiscardNotice(op.kind.rawValue, reason))
}

// inlined: stillHasItsTurn: keepsItsTurn
