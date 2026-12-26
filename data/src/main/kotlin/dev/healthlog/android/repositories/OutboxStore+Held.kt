package dev.healthlog.android.repositories

/**
 * A sign-in gives the rows of the account their attempts back. Rows with one of the [keepingMarkers] keep theirs, and
 * so does a dose that used them up: it is looked for on the server before it goes out, see [lookAfterTheWait].
 */
internal suspend fun OutboxStore.resetAttempts(ownedBy: String, keepingMarkers: List<String>): Int {
    val due = operations.live().filter { row ->
        val isHeldDose = row.attempts >= OutboxReplayService.defaultMaxAttempts && takeKinds.any { it.rawValue == row.kindRaw }
        row.attempts > 0 && !isHeldDose && row.ownerUserID == ownedBy && !row.delivered && keepingMarkers.none { row.lastError?.startsWith(it) == true }
    }
    due.forEach { operations.resetAttempts(it.id) }
    return due.size
}

// omitted: requeueRetriableRowsOverBudget: heals rows of iOS 1.2; there was no such version here
