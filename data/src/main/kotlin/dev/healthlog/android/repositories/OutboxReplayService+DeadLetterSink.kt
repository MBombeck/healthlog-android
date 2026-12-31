package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.withContext

/** A write the replay no longer carries. Never without a word. */
data class OutboxDiscardNotice(val kind: String, val reason: Reason) {
    enum class Reason(override val rawValue: String) : RawRepresentable {
        serverRejected("serverRejected"),

        /** The medication is kept as a record only. */
        intakeNotTracked("intakeNotTracked"),
        responseUnreadable("responseUnreadable"),

        /** This version cannot read what it stored itself. */
        payloadUnreadable("payloadUnreadable"),
        unroutable("unroutable"),
    }
}

val OutboxReplayService.isDeadLetterSinkAttached: Boolean
    get() = onDeadLettered != null

/** Also hands over what happened before. */
suspend fun OutboxReplayService.attachDeadLetterSink(sink: suspend (Int) -> Unit) = withContext(isolation) {
    onDeadLettered = sink
    val buffered = deadLetteredBeforeSink
    deadLetteredBeforeSink = 0
    if (buffered > 0) sink(buffered)
}

suspend fun OutboxReplayService.attachDiscardSink(sink: suspend (List<OutboxDiscardNotice>) -> Unit) = withContext(isolation) {
    onDiscarded = sink
    val buffered = discardedBeforeSink.toList()
    discardedBeforeSink.clear()
    if (buffered.isNotEmpty()) sink(buffered)
}

internal suspend fun OutboxReplayService.publishDiscard(notice: OutboxDiscardNotice) {
    val sink = onDiscarded
    if (sink == null) discardedBeforeSink += notice else sink(listOf(notice))
}

/** A dose leaves the queue: landed it stays resolved, given up it is open again. */
internal suspend fun OutboxReplayService.settleOwnDose(op: OutboxQueue.Operation, landed: Boolean) {
    noteDoseSettled(op)
    if (op.kind in OutboxReplayService.doseKinds) {
        medicationsRepo.settleOwnDose(writeKey = op.idempotencyKey, landed = landed, replacedTake = replacedTake(op))
    }
}

/** Rows whose key stayed on the old phone, and doses that lay in a broken file. */
internal suspend fun OutboxReplayService.reportUnreadableRows() = withContext(isolation) {
    val user = currentUserProvider() ?: return@withContext
    for (row in tryOrNull { outbox.takeUnreadableDiscards(ownedBy = user) }.orEmpty()) {
        publishDiscard(OutboxDiscardNotice(row.kindRaw, OutboxDiscardNotice.Reason.payloadUnreadable))
    }
}

/** Only what HealthLog turned away once more just now is given up, and never a dose. */
internal suspend fun OutboxReplayService.sweepDeadLetters(now: Instant) {
    val newlyDead = tryOrNull { outbox.markDeadLetters(rerun.countedThisPass.toSet(), maxAttempts, deadLetterMinAge, now) }.orEmpty()
    if (newlyDead.isEmpty()) return
    for (op in newlyDead) {
        settleOwnDose(op, landed = false)
        HLLog.outbox.error("Op ${op.kind.rawValue} dead-lettered after ${op.attempts} attempts (recoverable)")
    }
    val sink = onDeadLettered
    if (sink == null) deadLetteredBeforeSink += newlyDead.size else sink(newlyDead.size)
}
