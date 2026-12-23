package dev.healthlog.android.repositories

import java.util.UUID

/** "Send again" for a row the replay holds back. The note about an unconfirmed send stays. */
internal suspend fun OutboxStore.rearm(id: UUID): Boolean {
    val row = operations.live().firstOrNull { it.id == id.toString() } ?: return false
    operations.resetAttempts(row.id)
    if (OutboxReplayService.unconfirmedSince(row.lastError) == null) operations.clearLastError(row.id)
    return true
}

/** A sign-in gives the rows of the account their attempts back. Rows with one of the [keepingMarkers] keep theirs. */
internal suspend fun OutboxStore.resetAttempts(ownedBy: String, keepingMarkers: List<String>): Int {
    val due = operations.live().filter { row ->
        row.attempts > 0 && row.ownerUserID == ownedBy && !row.delivered && keepingMarkers.none { row.lastError?.startsWith(it) == true }
    }
    due.forEach { operations.resetAttempts(it.id) }
    return due.size
}

// omitted: requeueRetriableRowsOverBudget: heals rows of iOS 1.2; there was no such version here
