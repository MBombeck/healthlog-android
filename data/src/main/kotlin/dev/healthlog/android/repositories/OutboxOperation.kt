package dev.healthlog.android.repositories

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/** A write that has not reached the server yet. The payload is sealed, see [OutboxPayloadCiphering]. */
@Entity(tableName = "outbox_operations")
class OutboxOperation(
    @PrimaryKey val id: String,
    /** The text of the kind, so a kind of a later version can lie here unread. */
    val kindRaw: String,
    val payload: ByteArray,
    /** Kept over a restart, so the server recognises the second attempt. */
    val idempotencyKey: String,
    /** Milliseconds since 1970, like every time here. */
    val createdAt: Long,
    val attempts: Int = 0,
    val lastAttemptAt: Long? = null,
    val lastError: String? = null,
    /** The account that wrote it. It is sent for no other. */
    val ownerUserID: String? = null,
    /** Given up, but kept. */
    val deadLettered: Boolean = false,
    val deadLetteredAt: Long? = null,
    /** The server has it. Only the row still has to go. */
    val delivered: Boolean = false,
    /** The record the write is about, first under the id the app made up. */
    val clientEntityId: String? = null,
)

@Dao
internal interface OutboxOperationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: OutboxOperation)

    @Query("SELECT * FROM outbox_operations WHERE deadLettered = 0 ORDER BY createdAt ASC, rowid ASC")
    suspend fun live(): List<OutboxOperation>

    @Query("SELECT * FROM outbox_operations WHERE deadLettered = 1 ORDER BY createdAt ASC, rowid ASC")
    suspend fun deadLettered(): List<OutboxOperation>

    @Query("UPDATE outbox_operations SET payload = :payload WHERE id = :id AND deadLettered = 0 AND delivered = 0")
    suspend fun replacePayload(id: String, payload: ByteArray): Int

    /** The same record under its new name: the row may be given up and is still the same write. */
    @Query("UPDATE outbox_operations SET payload = :payload WHERE id = :id")
    suspend fun rewritePayload(id: String, payload: ByteArray)

    @Query("DELETE FROM outbox_operations WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE outbox_operations SET attempts = attempts + 1, lastAttemptAt = :now, lastError = COALESCE(:lastError, lastError) WHERE id = :id")
    suspend fun incrementAttempts(id: String, lastError: String?, now: Long)

    @Query("UPDATE outbox_operations SET lastAttemptAt = :now, lastError = COALESCE(:lastError, lastError) WHERE id = :id")
    suspend fun touchAttempt(id: String, lastError: String?, now: Long)

    @Query("UPDATE outbox_operations SET clientEntityId = :to WHERE clientEntityId = :from")
    suspend fun remapEntity(from: String, to: String): Int

    /** All attempts again, and nothing noted. */
    @Query(
        "UPDATE outbox_operations SET attempts = 0, lastAttemptAt = NULL, lastError = NULL " +
            "WHERE clientEntityId = :entity AND deadLettered = 0 AND kindRaw IN (:kinds)",
    )
    suspend fun startAnew(entity: String, kinds: List<String>)

    @Query("DELETE FROM outbox_operations")
    suspend fun deleteAll()

    @Query("UPDATE outbox_operations SET deadLettered = 1, deadLetteredAt = :now, lastError = COALESCE(:lastError, lastError) WHERE id = :id AND deadLettered = 0")
    suspend fun markDeadLetter(id: String, lastError: String?, now: Long): Int

    @Query(
        "UPDATE outbox_operations SET deadLettered = 0, deadLetteredAt = NULL, attempts = 0, lastAttemptAt = NULL, lastError = NULL " +
            "WHERE id = :id AND deadLettered = 1",
    )
    suspend fun resubmit(id: String): Int

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE deadLettered = 1")
    suspend fun deadLetterCount(): Int

    @Query("UPDATE outbox_operations SET delivered = 1 WHERE id = :id")
    suspend fun markDelivered(id: String)

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE id = :id")
    suspend fun count(id: String): Int

    @Query("UPDATE outbox_operations SET idempotencyKey = :key WHERE id = :id")
    suspend fun setKey(id: String, key: String)

    @Query("UPDATE outbox_operations SET lastError = :note WHERE id = :id")
    suspend fun setLastError(id: String, note: String?)

    @Query("UPDATE outbox_operations SET attempts = 0, lastAttemptAt = NULL WHERE id = :id AND deadLettered = 0")
    suspend fun resetAttempts(id: String): Int
}

@Database(entities = [OutboxOperation::class], version = 1, exportSchema = false)
internal abstract class OutboxDatabase : RoomDatabase() {
    abstract fun operations(): OutboxOperationDao
}

// omitted: OutboxSchemaV1, versionIdentifier, models: Room keeps the version at the database
