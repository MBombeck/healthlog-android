package dev.healthlog.android.cache

import android.content.Context
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.tryOrNull

/** The shelf the app starts with. A broken file is thrown away: everything on it can be fetched again. */
suspend fun SWRCache.Companion.makeWithRecovery(context: Context, cipher: OutboxPayloadCiphering): SWRCache {
    repeat(2) { attempt ->
        val cache = makePersistent(context, cipher)
        // Room opens the file with the first question.
        if (tryOrNull { cache.rowCount() } != null) return cache
        if (attempt == 0) {
            HLLog.cache.error("Cache store unusable, rebuilt")
            context.deleteDatabase(storeName)
        }
    }
    HLLog.cache.error("Cache store unusable again, kept in memory")
    return makeInMemory(context, cipher)
}

// omitted: makeWithRecoveryTask: AppContainer starts the coroutine
