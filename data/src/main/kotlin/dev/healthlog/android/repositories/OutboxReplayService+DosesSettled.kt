package dev.healthlog.android.repositories

// **A dose never stands open longer than until the answer of the server.**
//
// While a write waits, every page shows what the person asked for. When it ends
// any other way (the server had a take already, refused the delete, found the
// row changed, gave the edit up), that picture is wrong, and an undo that ends
// so leaves a taken dose standing as open. So whenever a write that changes a
// dose has left the queue, however it ended, today is read again once, after
// the pass.

/** Every kind that changes what a dose shows. */
internal val OutboxReplayService.Companion.doseChangingKinds: Set<OutboxKind>
    get() = takeKinds + doseChangeKinds

fun OutboxReplayService.setDosesSettledNotifier(notifier: (suspend () -> Unit)?) {
    dosesSettledNotifier = notifier
}

internal fun OutboxReplayService.noteDoseSettled(op: OutboxQueue.Operation) {
    if (op.kind in OutboxReplayService.doseChangingKinds) hasSettledDoses = true
}

/** Outside the pass and its guard: a slow read holds no write up. */
internal suspend fun OutboxReplayService.publishSettledDoses() {
    val notifier = dosesSettledNotifier
    if (!hasSettledDoses || notifier == null) return
    hasSettledDoses = false
    notifier()
}
