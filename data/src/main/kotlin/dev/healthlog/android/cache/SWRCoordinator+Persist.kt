package dev.healthlog.android.cache

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer

/** When the row a read of [key] answers from was written; null for none. A fetched value may still be on its way to the shelf. */
suspend fun SWRCoordinator.writtenAt(key: CacheKey): Instant? = withContext(isolation) {
    val row = cache().readPayload(key)?.updatedAt
    listOfNotNull(row, landed[key.persistentHash]?.at, fetchedAt[key.persistentHash]).maxOrNull()
}

/**
 * The moment the last value of [key] speaks for: when its request left, whoever
 * sent it, and for a row an earlier process left when it was written. A fresh
 * value may come from a row or from a request that was already on its way, so it
 * can be older than the question of the reader.
 */
suspend fun SWRCoordinator.askedAt(key: CacheKey): Instant? =
    withContext(isolation) { requestedAt[key.persistentHash] ?: cache().readPayload(key)?.updatedAt }

/** Throws once `invalidateAll` ended the session [epoch] stands for. */
internal fun SWRCoordinator.requireSession(epoch: Int, key: CacheKey) {
    if (epoch == sessionEpoch) return
    HLLog.cache.notice("SWR read ended for ${key.canonicalString} (stale session)")
    throw HLError.Canceled
}

internal fun SWRCoordinator.writeGeneration(key: CacheKey): Int = writeGenerations[key.persistentHash] ?: 0

internal fun SWRCoordinator.bumpWriteGeneration(key: CacheKey) {
    writeGenerations[key.persistentHash] = writeGeneration(key) + 1
    // A write is newer than whatever a fetch brought.
    landed.remove(key.persistentHash)
    fetchedAt.remove(key.persistentHash)
}

/**
 * A row another reader fetched since this one looked. Looking takes time, and a fetch that began and ended meanwhile
 * was neither on its way nor seen: the same question went to the server twice within moments. Null when nothing newer
 * than [than] came, when it is old again, or when a write came after it.
 */
internal suspend fun <T : Any> SWRCoordinator.fresherRow(key: CacheKey, serializer: KSerializer<T>, than: Instant?): T? {
    landedRow<T>(key)?.let { return it.value }
    val at = fetchedAt[key.persistentHash] ?: return null
    if (than != null && at <= than) return null
    return storedRow(key, serializer)?.takeUnless { it.isStale(per = key) }?.value
}

/**
 * Fetched, but not on the shelf yet. Without it, a second reader in between
 * would find an old row and ask the server once more.
 */
internal class LandedValue(val write: UUID, val value: Any, val at: Instant)

@Suppress("UNCHECKED_CAST")
internal fun <T : Any> SWRCoordinator.landedRow(key: CacheKey): Cached<T>? =
    landed[key.persistentHash]?.let { Cached(it.value as T, it.at) }?.takeUnless { it.isStale(per = key) }

internal fun SWRCoordinator.forgetLanded(writtenBy: UUID) {
    landed.entries.firstOrNull { it.value.write == writtenBy }?.let { landed.remove(it.key) }
}

internal suspend fun <T : Any> SWRCoordinator.fetchAndWriteThrough(
    key: CacheKey,
    serializer: KSerializer<T>,
    epoch: Int,
    fetch: suspend () -> T,
): T {
    val generation = writeGeneration(key)
    // Neither the value nor the failure of a session that ended meanwhile reaches the caller: the
    // stores were cleared, and one that still took it would show the data of one account to the next.
    val askedAt = HLClock.now()
    val fresh = try {
        fetch()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        requireSession(epoch, key)
        if ((error as? HLError)?.deniesData == true && generation == writeGeneration(key)) dropDenied(key)
        throw error
    }
    requireSession(epoch, key)
    requestedAt[key.persistentHash] = askedAt
    handedOut(key)
    // Someone wrote the key meanwhile. The caller gets the value, the shelf keeps the newer one.
    if (generation != writeGeneration(key)) {
        HLLog.cache.notice("SWR persist skipped for ${key.canonicalString}: key written during revalidation")
        return fresh
    }
    val payload = tryOrNull { hlJson.encodeToString(serializer, fresh).encodeToByteArray() }
    if (payload == null) {
        HLLog.cache.warning("Cache encode failed for ${key.canonicalString}")
        return fresh
    }
    noteCurrent(key)
    landed[key.persistentHash] = LandedValue(schedulePersist(key, payload, epoch), fresh, HLClock.now())
    fetchedAt[key.persistentHash] = HLClock.now()
    return fresh
}

/** Not this account's any more, or gone: a start without a connection must not show it either. */
private suspend fun SWRCoordinator.dropDenied(key: CacheKey) {
    bumpWriteGeneration(key)
    outdatedHere -= key.persistentHash
    settlePendingWrites(listOf(key))
    tryOrNull { cache().remove(listOf(key)) } ?: HLLog.cache.warning("Cache remove failed for ${key.canonicalString}")
}

/** Writes later, so the page is not kept waiting. */
internal fun SWRCoordinator.schedulePersist(key: CacheKey, payload: ByteArray, epoch: Int): UUID {
    val id = UUID.randomUUID()
    val hash = key.persistentHash
    val generation = writeGeneration(key)
    // Lazy, so the handle is stored before the coroutine can remove it.
    val task = tasks.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
        try {
            if (!persistIsCurrent(epoch, hash, generation)) return@launch
            persistGate?.invoke()
            if (tryOrNull { write(key, payload) } == null) HLLog.cache.warning("Cache write failed for ${key.canonicalString}")
        } finally {
            finishPendingWrite(id)
        }
    }
    pendingWrites[id] = task
    pendingWriteHashes[id] = hash
    task.start()
    return id
}

internal fun SWRCoordinator.persistIsCurrent(epoch: Int, hash: String, generation: Int): Boolean =
    epoch == sessionEpoch && generation == (writeGenerations[hash] ?: 0)

/** A row on its way never lands after something newer: the newer one waits for it. */
internal suspend fun SWRCoordinator.settlePendingWrites(keys: List<CacheKey>) {
    val hashes = keys.map { it.persistentHash }.toSet()
    pendingWriteHashes.filterValues { it in hashes }.keys.mapNotNull { pendingWrites[it] }.forEach { it.join() }
}

// omitted: passPersistGate, setPersistGate: a test sets `persistGate` itself
