package dev.healthlog.android.repositories

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.tryOrNull

/**
 * Opens the outbox at start. Swift: `recoverOrDegradeStore`. A broken file is
 * moved aside and never deleted: it holds writes nobody else has. When the file
 * just cannot be opened now, this run leaves it alone: a write is sent without
 * being stored first, and fails openly when it does not get through.
 */
suspend fun OutboxStore.Companion.recoverOrDegradeStore(context: Context, cipher: OutboxPayloadCiphering): OutboxStore {
    val first = open(context, cipher)
    if (first.store != null) return first.store
    if (first.isCorrupt) {
        HLLog.outbox.error("Outbox store corrupt, moving aside (not deleting)")
        val file = context.getDatabasePath(storeName)
        for (suffix in listOf("", "-wal", "-shm")) {
            tryOrNull { file.resolveSibling(file.name + suffix).renameTo(file.resolveSibling("$storeName.corrupt-${HLClock.now().epochSecond}$suffix")) }
        }
        open(context, cipher).store?.let { return it }
    }
    HLLog.outbox.error("Outbox store unavailable, nothing is queued in this run")
    return makeInMemory(context, cipher, isLasting = false)
}

private class Opening(val store: OutboxStore?, val isCorrupt: Boolean)

private suspend fun OutboxStore.Companion.open(context: Context, cipher: OutboxPayloadCiphering): Opening = try {
    // Room opens the file with the first question.
    Opening(makePersistent(context, cipher).also { it.deadLetterCount() }, isCorrupt = false)
} catch (_: SQLiteDatabaseCorruptException) {
    Opening(null, isCorrupt = true)
} catch (cancellation: kotlinx.coroutines.CancellationException) {
    throw cancellation
} catch (_: Exception) {
    Opening(null, isCorrupt = false)
}
