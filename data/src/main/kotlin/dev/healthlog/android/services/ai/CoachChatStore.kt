package dev.healthlog.android.services.ai

import dev.healthlog.android.models.CoachChatMessage
import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.fromRawValue
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.toByteString

/**
 * The open conversation with the coach as this phone keeps it, over the end of
 * the process. iOS has a table for it; here it is one sealed file, read once and
 * written whole. When it cannot be read or written the conversation lives in
 * memory: it is a copy, the server has its own.
 */
class CoachChatStore(
    /** Null: everything stays in memory. */
    private val file: File?,
    private val cipher: OutboxPayloadCiphering?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    @Serializable
    private data class Row(val id: String, val userID: String, val role: String, val text: String, val createdAt: Long)

    private val mutex = Mutex()
    private var rows: List<Row>? = null

    /** The oldest first. */
    suspend fun fetch(userID: String): List<CoachChatMessage> = held { it }.filter { it.userID == userID }.map {
        CoachChatMessage(
            id = UUID.fromString(it.id),
            userID = it.userID,
            role = CoachChatRole.entries.fromRawValue(it.role) ?: CoachChatRole.assistant,
            text = it.text,
            createdAt = Instant.ofEpochMilli(it.createdAt),
        )
    }

    suspend fun insert(message: CoachChatMessage) {
        val row = Row(message.id.toString(), message.userID, message.role.rawValue, message.text, message.createdAt.toEpochMilli())
        held { all ->
            val others = all.filter { it.userID != row.userID }
            others + (all.filter { it.userID == row.userID } + row).takeLast(fetchLimit)
        }
    }

    suspend fun clear(userID: String) {
        held { all -> all.filter { it.userID != userID } }
    }

    suspend fun clearAll() {
        held { emptyList() }
    }

    private suspend fun held(change: (List<Row>) -> List<Row>): List<Row> = mutex.withLock {
        withContext(dispatcher) {
            val before = rows ?: read()
            val after = change(before)
            if (after != before) write(after)
            rows = after
            after
        }
    }

    private fun read(): List<Row> {
        if (file == null || cipher == null || !file.exists()) return emptyList()
        return try {
            decodeJSON<List<Row>>(cipher.decrypt(file.readBytes().toByteString()).toByteArray())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.storage.warning("Coach chat cannot be read: ${error.javaClass.simpleName}")
            emptyList()
        }
    }

    private fun write(rows: List<Row>) {
        if (file == null || cipher == null) return
        try {
            if (rows.isEmpty()) {
                file.delete()
                return
            }
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeBytes(cipher.encrypt(encodeJSON(rows).toByteString()).toByteArray())
            check(part.renameTo(file))
        } catch (error: Exception) {
            HLLog.storage.warning("Coach chat cannot be written: ${error.javaClass.simpleName}")
        }
    }

    private companion object {
        /** As many turns as a page ever shows. */
        const val fetchLimit = 500
    }
}

// omitted: makeWithRecovery, makePersistent, makeInMemory, persistentStoreURL, applyFileProtection, container: the table of iOS; the file is sealed with a key of this phone
