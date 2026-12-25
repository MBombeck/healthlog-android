package dev.healthlog.android.cache

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.KSerializer

/** The stored answers. Everything goes through [SWRCoordinator]; this is the shelf. */
class SWRCache internal constructor(private val database: CacheDatabase) {
    private val snapshots = database.snapshots()

    /** The bytes and when they were written. Null for a row of another version. */
    suspend fun readPayload(key: CacheKey): Cached<ByteArray>? {
        val row = tryOrNull { snapshots.find(key.persistentHash) } ?: return null
        if (row.schemaVersion != CacheSchemaV1.currentSchemaVersion) {
            tryOrNull { snapshots.delete(listOf(row.keyHash)) } ?: HLLog.cache.error("Stale-schema cache row delete failed")
            return null
        }
        return Cached(row.payloadData, Instant.ofEpochMilli(row.updatedAt))
    }

    suspend fun <T : Any> read(key: CacheKey, serializer: KSerializer<T>): Cached<T>? {
        val raw = readPayload(key) ?: return null
        return Cached(decodePayload(raw.value, key, serializer) ?: return null, raw.updatedAt)
    }

    suspend fun write(key: CacheKey, payload: ByteArray, at: Instant = HLClock.now()) =
        snapshots.write(CachedSnapshot(key.persistentHash, payload, at.toEpochMilli()))

    /** Deletes the rows, but for those that outlive a change: they are old from now on, and the next read asks the server. */
    suspend fun invalidate(keys: List<CacheKey>, now: Instant = HLClock.now()) {
        val (kept, dropped) = keys.partition { it.outlivesChange }
        snapshots.delete(dropped.map { it.persistentHash })
        for (key in kept) {
            val row = readPayload(key) ?: continue
            write(key, row.value, at = minOf(row.updatedAt, now.addingTimeInterval(-key.staleAfter - 1)))
        }
    }

    /** On sign-out: the next account must never see a row of this one. */
    suspend fun invalidateAll() = snapshots.deleteAll()

    /** Seconds. Answers how many rows went. */
    suspend fun sweepOlderThan(maxAge: Double, now: Instant = HLClock.now()): Int =
        snapshots.deleteOlderThan(now.addingTimeInterval(-maxAge).toEpochMilli())

    /** Lets the oldest go. Rows of the same moment as the last of them go along. */
    suspend fun sweepKeepingNewest(maxRows: Int): Int = database.withTransaction {
        val total = snapshots.count()
        if (maxRows <= 0 || total <= maxRows) 0 else snapshots.deleteOldest(dropCount = total - maxRows)
    }

    suspend fun rowCount(): Int = snapshots.count()

    companion object {
        /** Null when the bytes are no longer readable. That counts as nothing stored. */
        internal fun <T : Any> decodePayload(payload: ByteArray, key: CacheKey, serializer: KSerializer<T>): T? =
            tryOrNull { hlJson.decodeFromString(serializer, payload.decodeToString()) }
                .also { if (it == null) HLLog.cache.warning("Cache decode failed for ${key.canonicalString}") }

        const val storeName = "HealthLogCache"

        /** In the storage Android opens with the first unlock after a restart, as on iOS. */
        fun makePersistent(context: Context): SWRCache =
            SWRCache(Room.databaseBuilder(context.applicationContext, CacheDatabase::class.java, storeName).fallbackToDestructiveMigration(true).build())

        /** For tests, and when the file cannot be opened. */
        fun makeInMemory(context: Context): SWRCache =
            SWRCache(Room.inMemoryDatabaseBuilder(context.applicationContext, CacheDatabase::class.java).build())
    }
}

// omitted: persistentStoreURL, applyFileProtection: Room and Android decide where the file lies and when it is readable
