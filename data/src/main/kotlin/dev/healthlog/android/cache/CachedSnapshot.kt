package dev.healthlog.android.cache

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** One stored answer of the server. One table for all kinds, so a changed model is no change of the schema. */
@Entity(tableName = "cached_snapshots")
class CachedSnapshot(
    @PrimaryKey val keyHash: String,
    /** Sealed, see [SWRCache]. */
    val payloadData: ByteArray,
    /** Milliseconds since 1970. */
    val updatedAt: Long,
    /** A row of another version reads as none. */
    val schemaVersion: Int = CacheSchemaV1.currentSchemaVersion,
)

object CacheSchemaV1 {
    /** Raise it when an old row would be read wrongly. */
    const val currentSchemaVersion = 1
}

@Dao
internal interface CachedSnapshotDao {
    @Query("SELECT * FROM cached_snapshots WHERE keyHash = :keyHash")
    suspend fun find(keyHash: String): CachedSnapshot?

    @Query("SELECT * FROM cached_snapshots WHERE keyHash IN (:keyHashes) ORDER BY updatedAt DESC LIMIT 1")
    suspend fun newest(keyHashes: List<String>): CachedSnapshot?

    @Upsert
    suspend fun write(row: CachedSnapshot)

    @Query("DELETE FROM cached_snapshots WHERE keyHash IN (:keyHashes)")
    suspend fun delete(keyHashes: List<String>)

    /** Never younger than it was. */
    @Query("UPDATE cached_snapshots SET updatedAt = MIN(updatedAt, :updatedAt) WHERE keyHash IN (:keyHashes)")
    suspend fun age(keyHashes: List<String>, updatedAt: Long)

    @Query("DELETE FROM cached_snapshots")
    suspend fun deleteAll()

    @Query("DELETE FROM cached_snapshots WHERE updatedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int

    @Query(
        "DELETE FROM cached_snapshots WHERE updatedAt <= " +
            "(SELECT updatedAt FROM cached_snapshots ORDER BY updatedAt ASC LIMIT 1 OFFSET :dropCount - 1)",
    )
    suspend fun deleteOldest(dropCount: Int): Int

    @Query("SELECT COUNT(*) FROM cached_snapshots")
    suspend fun count(): Int
}

/** Version 1 held the answers in the clear. Room drops its rows; they are fetched again. */
@Database(entities = [CachedSnapshot::class], version = 2, exportSchema = false)
internal abstract class CacheDatabase : RoomDatabase() {
    abstract fun snapshots(): CachedSnapshotDao
}

/** A stored value and when it was stored. One [isInAnotherLanguage] shows until the new answer is here, and is never fresh. */
data class Cached<T>(val value: T, val updatedAt: Instant, val isInAnotherLanguage: Boolean = false) {
    fun isStale(per: CacheKey, now: Instant = HLClock.now()): Boolean {
        if (isInAnotherLanguage) return true
        val isEmpty = (value as? EmptyCacheAnswer)?.isEmptyAnswer == true
        return now.timeIntervalSince(updatedAt) > (if (isEmpty) per.staleAfterWhenEmpty else per.staleAfter)
    }
}

// omitted: versionIdentifier, models: Room keeps the version at the database
