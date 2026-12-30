package dev.healthlog.android.cache

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.KSerializer
import okio.ByteString.Companion.toByteString

/**
 * The stored answers. Everything goes through [SWRCoordinator]; this is the
 * shelf. What stands on it is sealed like the outbox: it is all that a start
 * without a connection shows, so it holds the readings of the person.
 */
class SWRCache internal constructor(private val database: CacheDatabase, private val cipher: OutboxPayloadCiphering) {
    private val snapshots = database.snapshots()

    /**
     * The bytes and when they were written. Null for a row of another version,
     * and for one that cannot be opened. Without a row in the interface language
     * the one of another is read, so a changed language empties no page.
     */
    suspend fun readPayload(key: CacheKey): Cached<ByteArray>? {
        val row = tryOrNull { snapshots.find(key.persistentHash) ?: snapshots.newest(key.hashesInOtherLanguages) } ?: return null
        if (row.schemaVersion != CacheSchemaV1.currentSchemaVersion) {
            tryOrNull { snapshots.delete(listOf(row.keyHash)) } ?: HLLog.cache.error("Stale-schema cache row delete failed")
            return null
        }
        val payload = try {
            cipher.decrypt(row.payloadData.toByteString()).toByteArray()
        } catch (_: OutboxPayloadCiphering.CipherError.KeyUnavailable) {
            // No answer about the key says nothing about the row.
            HLLog.cache.error("Cache key unavailable, row left untouched")
            return null
        } catch (_: Exception) {
            tryOrNull { snapshots.delete(listOf(row.keyHash)) } ?: HLLog.cache.error("Unreadable cache row delete failed")
            return null
        }
        return Cached(payload, Instant.ofEpochMilli(row.updatedAt), isInAnotherLanguage = row.keyHash != key.persistentHash)
    }

    suspend fun <T : Any> read(key: CacheKey, serializer: KSerializer<T>): Cached<T>? {
        val raw = readPayload(key) ?: return null
        return Cached(decodePayload(raw.value, key, serializer) ?: return null, raw.updatedAt, raw.isInAnotherLanguage)
    }

    /** The row takes the place of the one in another language: a key never has two. */
    suspend fun write(key: CacheKey, payload: ByteArray, at: Instant = HLClock.now()) {
        val row = CachedSnapshot(key.persistentHash, cipher.encrypt(payload.toByteString()).toByteArray(), at.toEpochMilli())
        database.withTransaction {
            snapshots.write(row)
            snapshots.delete(key.hashesInOtherLanguages)
        }
    }

    /**
     * After a change the rows are old, not gone: the next read asks the server,
     * and without a connection they are still there after a restart. Deleted
     * they made a page say that there is nothing.
     */
    suspend fun invalidate(keys: List<CacheKey>, now: Instant = HLClock.now()) = database.withTransaction {
        for (key in keys) snapshots.age(key.hashesInOtherLanguages + key.persistentHash, now.addingTimeInterval(-maxOf(key.staleAfter, key.staleAfterWhenEmpty) - 1).toEpochMilli())
    }

    /** For what the person deleted for good. */
    suspend fun remove(keys: List<CacheKey>) = database.withTransaction {
        for (key in keys) snapshots.delete(key.hashesInOtherLanguages + key.persistentHash)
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
        fun makePersistent(context: Context, cipher: OutboxPayloadCiphering): SWRCache =
            SWRCache(Room.databaseBuilder(context.applicationContext, CacheDatabase::class.java, storeName).fallbackToDestructiveMigration(true).build(), cipher)

        /** For tests, and when the file cannot be opened. */
        fun makeInMemory(context: Context, cipher: OutboxPayloadCiphering = PlainOutboxPayloads()): SWRCache =
            SWRCache(Room.inMemoryDatabaseBuilder(context.applicationContext, CacheDatabase::class.java).build(), cipher)
    }
}

// omitted: persistentStoreURL, applyFileProtection: Room and Android decide where the file lies and when it is readable
