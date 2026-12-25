package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.tryOrNull

/** Told when a waiting dose turned out to be recorded already. */
fun OutboxReplayService.setAlreadyTakenNotifier(notifier: (suspend (MedicationAlreadyTaken) -> Unit)?) {
    alreadyTakenNotifier = notifier
}

/** Finished like a delivered row, and never a failure. */
internal suspend fun OutboxReplayService.onAlreadyTaken(op: OutboxQueue.Operation, already: MedicationAlreadyTaken) {
    deliveredIDs.add(op.id)
    tryOrNull { outbox.markDelivered(op.id) }
    HLLog.outbox.info("Op ${op.kind.rawValue} already taken on the server, delivered")
    completeDelivery(op)
    alreadyTakenNotifier?.invoke(already)
}

/** Writes that record a dose, and so have a note in the shared ledger. */
internal val OutboxReplayService.Companion.doseKinds: Set<OutboxKind>
    get() = takeKinds + OutboxKind.updateIntake

/** The take a waiting skip was to change on purpose. Given up, that take stands as before. */
internal fun replacedTake(op: OutboxQueue.Operation): SeenIntake? =
    if (op.kind != OutboxKind.updateIntake) null else tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.UpdateIntake>(op.payload) }
        ?.takeIf { it.patch.skipped == true }?.seen?.takeIf { it.takenAt != null }

// omitted: AlreadyTakenNotifier: a name for the function type
