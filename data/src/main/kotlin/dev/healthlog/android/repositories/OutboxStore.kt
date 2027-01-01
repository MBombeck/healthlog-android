package dev.healthlog.android.repositories

import android.content.Context
import androidx.room.Room
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** The rows of the outbox. Only [OutboxQueue] touches it. */
class OutboxStore internal constructor(
    database: OutboxDatabase,
    private val cipher: OutboxPayloadCiphering,
    /**
     * False when the file could not be opened and memory stands in for it. Such
     * a store takes no row: it would be gone with the process, and the write
     * counts as saved once it has one. iOS takes it all the same.
     */
    internal val isLasting: Boolean = true,
    /** Lies next to the file from the moment a broken one is moved aside until the doses in it are settled. */
    internal val lossMark: File? = null,
) {
    internal val operations = database.operations()

    /** Rows that could not be opened and were deleted, until the replay has said so. */
    internal val unreadableDiscards = mutableListOf<OutboxUnreadableDiscard>()

    /**
     * Every row that may still be sent, oldest first, its payload opened.
     *
     * A row that can never be opened again goes. When the Keystore merely gives
     * no answer, nothing goes: the next read asks again.
     */
    suspend fun snapshot(): List<OutboxOperationSnapshot> {
        val snapshots = mutableListOf<OutboxOperationSnapshot>()
        for (row in operations.live()) {
            try {
                snapshots += OutboxOperationSnapshot(row, cipher.decrypt(row.payload.toByteString()))
            } catch (error: OutboxPayloadCiphering.CipherError.KeyUnavailable) {
                HLLog.outbox.error("Outbox key unavailable, rows left untouched")
                throw error
            } catch (_: Exception) {
                discardUnreadable(row)
            }
        }
        return snapshots
    }

    suspend fun enqueue(
        id: UUID,
        kindRaw: String,
        payload: ByteString,
        idempotencyKey: String,
        createdAt: Instant,
        attempts: Int = 0,
        ownerUserID: String? = null,
        clientEntityId: String? = null,
        lastError: String? = null,
        isSetAside: Boolean = false,
    ) {
        if (!isLasting) throw IOException("the outbox file is not open")
        operations.insert(
            OutboxOperation(
                id = id.toString(),
                kindRaw = kindRaw,
                payload = cipher.encrypt(payload).toByteArray(),
                idempotencyKey = idempotencyKey,
                createdAt = createdAt.toEpochMilli(),
                attempts = attempts,
                lastError = lastError,
                ownerUserID = ownerUserID,
                clientEntityId = clientEntityId,
                deadLettered = isSetAside,
                deadLetteredAt = HLClock.now().toEpochMilli().takeIf { isSetAside },
            ),
        )
    }

    /** For a row that is set aside as well. */
    internal suspend fun rewritePayload(id: UUID, payload: ByteString) = operations.rewritePayload(id.toString(), cipher.encrypt(payload).toByteArray())

    /** Id, key, age and attempts stay. False when no waiting row has this id. */
    suspend fun replacePayload(id: UUID, payload: ByteString): Boolean =
        operations.replacePayload(id.toString(), cipher.encrypt(payload).toByteArray()) > 0

    suspend fun delete(id: UUID) = operations.delete(id.toString())

    suspend fun incrementAttempts(id: UUID, lastError: String?) =
        operations.incrementAttempts(id.toString(), lastError?.take(errorLength), HLClock.now().toEpochMilli())

    /** Notes the attempt without counting it: the failure was not the write's. */
    suspend fun touchAttempt(id: UUID, lastError: String?) =
        operations.touchAttempt(id.toString(), lastError?.take(errorLength), HLClock.now().toEpochMilli())

    /** The server gave the record its id. Everything waiting for it now names that one. */
    suspend fun applyEntityRemap(from: String, to: String): Int {
        val stamped = operations.remapEntity(from, to)
        // Whatever a change of a reading or a mood met before its entry was there, it was not this entry.
        if (stamped > 0) operations.startAnew(to, kinds = OutboxReplayService.instantKeyedDependentKinds.map { it.rawValue })
        // The rows that only name the record: a value of the metric, a reading of the marker. Given up ones too, they can be sent again.
        var rewritten = stamped
        for (row in operations.live() + operations.deadLettered()) {
            val kind = OutboxKind.entries.fromRawValue(row.kindRaw) ?: continue
            val payload = tryOrNull { cipher.decrypt(row.payload.toByteString()) } ?: continue
            val retargeted = ProvisionalReference.retargeted(payload, kind, from, to) ?: continue
            operations.rewritePayload(row.id, cipher.encrypt(retargeted).toByteArray())
            if (row.clientEntityId != to) rewritten += 1
        }
        return rewritten
    }

    suspend fun deleteAll() = operations.deleteAll()

    /** Only rows that used up their attempts and are older than [minAge] seconds. They are kept, not deleted. */
    suspend fun markDeadLetters(among: Set<UUID>, maxAttempts: Int, minAge: Double, now: Instant): List<OutboxOperationSnapshot> {
        val due = operations.live().filter {
            UUID.fromString(it.id) in among && it.attempts >= maxAttempts && now.timeIntervalSince(Instant.ofEpochMilli(it.createdAt)) >= minAge
        }
        return due.map { row ->
            operations.markDeadLetter(row.id, lastError = null, now = now.toEpochMilli())
            opened(row)
        }
    }

    suspend fun deadLetterCount(): Int = operations.deadLetterCount()

    suspend fun deadLetteredSnapshots(): List<OutboxOperationSnapshot> = operations.deadLettered().map(::opened)

    private fun opened(row: OutboxOperation): OutboxOperationSnapshot {
        val sealed = row.payload.toByteString()
        return OutboxOperationSnapshot(row, tryOrNull { cipher.decrypt(sealed) } ?: sealed)
    }

    /** Back into the queue, with all attempts again. */
    suspend fun resubmit(id: UUID): Boolean = operations.resubmit(id.toString()) > 0

    companion object {
        internal const val errorLength = 256
        const val storeName = "HealthLogOutbox"

        fun makePersistent(context: Context, cipher: OutboxPayloadCiphering): OutboxStore =
            OutboxStore(
                Room.databaseBuilder(context.applicationContext, OutboxDatabase::class.java, storeName).openHelperFactory(KeepsBrokenFile).build(),
                cipher, lossMark = lossMark(context),
            )

        internal fun lossMark(context: Context): File = context.getDatabasePath("$storeName.lost")

        /** For tests, and when the file cannot be opened. */
        fun makeInMemory(context: Context, cipher: OutboxPayloadCiphering, isLasting: Boolean = true): OutboxStore =
            OutboxStore(Room.inMemoryDatabaseBuilder(context.applicationContext, OutboxDatabase::class.java).build(), cipher, isLasting)
    }
}

/** A row as the rest of the app sees it, with the payload in clear. */
data class OutboxOperationSnapshot(
    val id: UUID,
    val kindRaw: String,
    val payload: ByteString,
    val idempotencyKey: String,
    val createdAt: Instant,
    val attempts: Int,
    val lastAttemptAt: Instant?,
    val lastError: String?,
    val ownerUserID: String?,
    val deadLettered: Boolean,
    val delivered: Boolean,
    val clientEntityId: String?,
) {
    internal constructor(row: OutboxOperation, payload: ByteString) : this(
        id = UUID.fromString(row.id),
        kindRaw = row.kindRaw,
        payload = payload,
        idempotencyKey = row.idempotencyKey,
        createdAt = Instant.ofEpochMilli(row.createdAt),
        attempts = row.attempts,
        lastAttemptAt = row.lastAttemptAt?.let(Instant::ofEpochMilli),
        lastError = row.lastError,
        ownerUserID = row.ownerUserID,
        deadLettered = row.deadLettered,
        delivered = row.delivered,
        clientEntityId = row.clientEntityId,
    )
}

// omitted: useCipher: the cipher comes with the constructor
// omitted: appGroupIdentifier, persistentStoreURL, appGroupContainerURL, outboxDirectory, migrateLegacySandboxStoreIfNeeded, applyFileProtection: Room and Android decide where the file lies and when it is readable
