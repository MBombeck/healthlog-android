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

// omitted: AlreadyTakenNotifier: a name for the function type
// omitted: doseKinds, replacedTake: see replacesTake in MedicationsRepository+WireBodies.kt
