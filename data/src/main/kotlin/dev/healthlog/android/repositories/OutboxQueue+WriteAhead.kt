package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Kinds that do no harm when they are sent again after more than a day, when the server has forgotten their key. */
internal val resendSafeAtAnyAge: Set<OutboxKind> = OutboxReplayService.deleteKinds + OutboxReplayService.externalIdDedupedKinds + setOf(
    OutboxKind.takeMedication, OutboxKind.logMedicationIntake, OutboxKind.updateIntake,
    OutboxKind.updateMeasurement, OutboxKind.updateMood, OutboxKind.updateMedication, OutboxKind.updateMedicationInventory,
    OutboxKind.updateThresholds, OutboxKind.updateInsightsLayout,
    OutboxKind.logCycleDayLog, OutboxKind.updateCycleDayLog, OutboxKind.cyclePeriod,
    OutboxKind.updateLab, OutboxKind.restoreLabs, OutboxKind.updateBiomarker,
    OutboxKind.updateIllnessEpisode, OutboxKind.restoreIllnessEpisode, OutboxKind.resolveIllnessEpisode, OutboxKind.upsertIllnessDayLog,
    OutboxKind.updateAllergy, OutboxKind.updateFamilyHistory, OutboxKind.updateCustomMetric, OutboxKind.updateCustomMetricEntry,
    OutboxKind.tickVisitQuestion,
    OutboxKind.coachAboutMeAdopt, OutboxKind.coachAboutMeDismissQuestion,
)

/** A tap on "Take" never vanishes: these keep their row whoever cancels the send. */
internal val takeKinds: Set<OutboxKind> = setOf(OutboxKind.takeMedication, OutboxKind.logMedicationIntake)

/**
 * What a person typed is never dropped: these hold words that stand nowhere
 * else. A cancelled send keeps its row as for a dose, and a refusal sets the row
 * aside instead of removing it, so the page can show the words and send them again.
 */
internal val typedTextKinds: Set<OutboxKind> = setOf(OutboxKind.addVisitQuestion)

/** What became of a write. Refused is neither: that is thrown. */
sealed interface WriteDelivery<out Result> {
    data class Landed<out Result>(val value: Result) : WriteDelivery<Result>

    /** Stored, and sent later. Saved as far as the person is concerned; [reason] says why not yet. */
    data class Queued(val reason: HLError) : WriteDelivery<Nothing>
}

/** [deliver] for a caller that tells "it waits" from a refusal by `shouldPersistToOutbox`. Whoever forgets to ask reports a failure for a write that is safe. */
suspend fun <Result> OutboxQueue.writeAhead(
    op: OutboxQueue.Operation,
    now: Instant = HLClock.now(),
    onPersisted: suspend () -> Unit = {},
    hold: suspend () -> Unit = {},
    send: suspend () -> Result,
): Result = when (val delivery = deliver(op, now, onPersisted, hold, send)) {
    is WriteDelivery.Landed -> delivery.value
    is WriteDelivery.Queued -> throw delivery.reason
}

/**
 * Stores the write, then sends it. There is no moment in which it is neither
 * stored nor on the server.
 *
 * Done: the row goes. No answer, no connection, an older change of the same
 * record still waits, or the server does not know the record yet: it stays.
 * Refused, or not even stored: it throws.
 *
 * [onPersisted] runs between the two, once the row is safe. A notification may
 * go from then on and not before. [hold] keeps it back after that, for the
 * seconds in which somebody can still say no: cancelled there, it never was.
 */
suspend fun <Result> OutboxQueue.deliver(
    op: OutboxQueue.Operation,
    now: Instant = HLClock.now(),
    onPersisted: suspend () -> Unit = {},
    hold: suspend () -> Unit = {},
    send: suspend () -> Result,
): WriteDelivery<Result> = withContext(isolation) {
    val targets = op.targetKeys
    // A take does not stand in the way of another. It only goes behind a change of its dose, see `changeWaits`.
    val doses = op.doseOrderKeys
    val isTake = op.kind in takeKinds
    val turns = if (isTake) targets else targets + doses
    val isBehindLive = beginTurn(op, targets, turns) || (isTake && doses.any { it in liveTargets })
    val isBehindWipe = !beginCycleSend(op)
    var isBehindChange = false
    try {
        isBehindChange = isTake && (isBehindLive || changeWaits(doses))
        val waitsItsTurn = isBehindLive || isBehindWipe || isBehindChange || op.isAboutUnsentRecord || isBehindWaiting(op, targets)
        liveSendIDs.add(op.id)
        val notesSend = !waitsItsTurn && (op.kind !in resendSafeAtAnyAge || notesSendForUndo(op.kind))
        val row = if (notesSend) op.copy(lastError = OutboxReplayService.unconfirmedMarker(op, now)) else op
        val seenAtStart = broadcastGeneration
        val persisted = try {
            // Cancelled in the middle, a row could stay behind that nobody takes away again.
            withContext(NonCancellable) { enqueueUnannounced(row) }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // No net. If the send fails too, the person is told below.
            HLLog.outbox.error("Write-ahead enqueue failed")
            false
        }
        try {
            if (persisted) onPersisted()
            hold()
            if (waitsItsTurn) return@withContext WriteDelivery.Queued(queueUp(op, turns + doses, persisted))
            val result = send()
            withContext(NonCancellable) {
                if (persisted) settleLanded(op.id, seenAtStart)
                dropSuperseded(by = op)
            }
            WriteDelivery.Landed(result)
        } catch (error: Exception) {
            withContext(NonCancellable) { settleFailed(op, error, persisted, notesSend, seenAtStart) }
            currentCoroutineContext().ensureActive()
            if (error is HLError && error.shouldPersistToOutbox) {
                if (!persisted) throw HLError.NotPersisted(error.toString())
                return@withContext WriteDelivery.Queued(error)
            }
            if (persisted && (op.kind in takeKinds || op.kind in typedTextKinds) && keepsRow(cancelledBy = error)) {
                return@withContext WriteDelivery.Queued(HLError.Network(HLError.Underlying.WriteCancelled))
            }
            throw error
        }
    } finally {
        liveSendIDs.remove(op.id)
        endCycleSend(op)
        endTurn(turns)
        // The change it waits for may lie in the queue already, or have ended a moment ago.
        if (isBehindChange) requestReplay()
    }
}

private suspend fun OutboxQueue.settleFailed(
    op: OutboxQueue.Operation,
    error: Exception,
    persisted: Boolean,
    notesSend: Boolean,
    seenAtStart: Long,
) {
    if (!persisted) return
    if (error is HLError && error.shouldPersistToOutbox) {
        // It never left the device: an ordinary waiting row.
        if (notesSend && !mayHaveLeftTheDevice(error, op.kind)) setLastError(null, op.id)
        broadcast()
        return
    }
    if ((op.kind in takeKinds || op.kind in typedTextKinds) && keepsRow(cancelledBy = error)) {
        HLLog.outbox.info("Write-ahead send without an end, row kept for replay")
        broadcast()
        return
    }
    if (op.kind in typedTextKinds) {
        // Not set aside, it is a live row under its key: the replay meets the same answer and sets it aside.
        if (tryOrNull { markDeadLetter(op.id, lastError = LogSanitizer.redact(error.toString())) } == null) HLLog.outbox.error("Refused write not set aside")
        return
    }
    tryOrNull { removeUnannounced(op.id) }
    if (broadcastGeneration != seenAtStart) broadcast()
}

/**
 * Cancelled with its task, or answered with something nobody can read: the
 * server may have the dose. Its key makes a second send the same dose. iOS drops
 * the row on an unreadable answer, and the dose then shows as open.
 */
internal fun keepsRow(cancelledBy: Throwable): Boolean =
    cancelledBy is CancellationException || cancelledBy == HLError.Canceled || cancelledBy is HLError.Decoding

private fun mayHaveLeftTheDevice(error: HLError, kind: OutboxKind): Boolean =
    // 504: the proxy handed the request on and got no answer in time.
    (error is HLError.Server && error.status == 504 && notesSendForUndo(kind)) ||
        error == HLError.Network(HLError.Underlying.WriteCancelled) || OutboxReplayService.mayHaveLanded(error, kind)

/**
 * Kinds that go out again at any age and still note a first send without an
 * answer: whoever takes such a write back asks whether the server may have it.
 * Without the note a change that timed out counted as never sent, and its undo
 * told the server nothing.
 */
private fun notesSendForUndo(kind: OutboxKind): Boolean = kind in resendSafeAtAnyAge && kind !in OutboxReplayService.externalIdDedupedKinds

/** The server has it. A row that cannot be removed is at least marked, so it is never sent again. */
private suspend fun OutboxQueue.settleLanded(id: UUID, seenAtStart: Long) {
    if (tryOrNull { removeUnannounced(id) } == null) {
        HLLog.outbox.error("Write-ahead remove failed")
        tryOrNull { resolvedStore().markDelivered(id) }
    }
    // Only when a listener was told of the row in between.
    if (broadcastGeneration != seenAtStart) broadcast()
}

/** Not while the first send runs, and not when the row is gone. */
internal suspend fun OutboxQueue.isReplayable(id: UUID): Boolean = withContext(isolation) {
    id !in liveSendIDs && tryOrNull { resolvedStore().exists(id) } != false
}

// omitted: recoverOrDegradeStore: in OutboxStoreRecovery.kt

/** Thrown by a write that is stored and goes out later. Saved, as far as the person is concerned. */
val Throwable.isWaitingInQueue: Boolean
    get() = this is HLError && shouldPersistToOutbox
