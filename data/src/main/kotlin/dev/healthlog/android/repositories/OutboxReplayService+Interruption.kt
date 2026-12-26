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

/**
 * The server knows these by their moment: a second reading or mood of the same
 * minute, kind and source is refused, never filed twice. The window does not
 * hold them back. Before, every entry made without a connection carried the
 * note "unconfirmed" although it had never left the phone, and one older than a
 * day was set aside unsent.
 */
internal val OutboxReplayService.Companion.instantKeyedKinds: Set<OutboxKind>
    get() = setOf(OutboxKind.createMeasurement, OutboxKind.logMood)

/** Changes that can be queued on a reading or a mood before it lands. */
internal val OutboxReplayService.Companion.instantKeyedDependentKinds: Set<OutboxKind>
    get() = setOf(OutboxKind.updateMeasurement, OutboxKind.deleteMeasurement, OutboxKind.updateMood, OutboxKind.deleteMood)

/** Such a row while its entry has not landed. Whatever it met so far, it was not the entry, so "unconfirmed" says nothing about it. */
internal fun OutboxReplayService.Companion.precedesItsEntry(op: OutboxQueue.Operation): Boolean =
    op.kind in instantKeyedDependentKinds && remapKey(of = op) != null

/** A refusal of these loses nothing. */
internal val OutboxReplayService.Companion.deleteKinds: Set<OutboxKind>
    get() = setOf(
        OutboxKind.deleteMeasurement, OutboxKind.bulkDeleteMeasurements, OutboxKind.deleteMood, OutboxKind.deleteMedication,
        OutboxKind.deleteIntake, OutboxKind.deleteMedicationSideEffect, OutboxKind.deleteMedicationInventory,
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
    return lastError.removePrefix(unconfirmedPrefix).toDoubleOrNull()?.let { Instant.ofEpochSecond(it.toLong()) }
}

/** The server may have it and has forgotten its key. */
private fun isPastResendWindow(op: OutboxQueue.Operation, now: Instant): Boolean {
    if (op.kind in OutboxReplayService.externalIdDedupedKinds || op.kind in OutboxReplayService.instantKeyedKinds) return false
    if (OutboxReplayService.precedesItsEntry(op)) return false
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

/** The request went out and no answer came. Without any connection it cannot have arrived. */
internal fun OutboxReplayService.Companion.mayHaveLanded(error: HLError, kind: OutboxKind): Boolean =
    kind !in externalIdDedupedKinds &&
        (error == HLError.Network(HLError.Underlying.Timeout) || error == HLError.Network(HLError.Underlying.ConnectionLost))

/** The mark stays, or a later timeout would open the window anew. */
internal fun OutboxReplayService.Companion.lastErrorKeepingUnconfirmed(op: OutboxQueue.Operation, sanitized: String): String =
    if (unconfirmedSince(op.lastError) != null) op.lastError ?: sanitized else sanitized

internal fun OutboxReplayService.Companion.refusalLosesNothing(op: OutboxQueue.Operation): Boolean = op.kind in deleteKinds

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
