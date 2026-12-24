package dev.healthlog.android.services

import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadDuplicate
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxPayloadCiphering.CipherError
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * The record a request is about, null for one's own. The record on the screen
 * is known to the client alone and only while the app runs: a file for the
 * record of a child, sent after the app was ended, would land in one's own.
 * The client refuses where the two differ.
 */
class RequestRecordBinding(val record: String?) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RequestRecordBinding>
}

/**
 * Keeps a file while it is on its way into the vault, sealed like the outbox.
 * Android may end an app that is not in front, and with it an upload; the job
 * [schedule] starts then takes it up again, under the key of the first attempt,
 * so the server stores it once. iOS has no such thing: an upload that breaks
 * off there is repeated by hand. What a person sees fail is repeated by hand
 * here too and not kept.
 */
class DocumentUploads(
    private val repository: DocumentsRepository,
    /** Null: nothing is kept. */
    private val directory: File?,
    private val cipher: OutboxPayloadCiphering?,
    private val currentOwner: () -> String?,
    /** The record on the screen, null for one's own. */
    private val selectedRecord: suspend () -> String?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Asks the system for a job that calls [finish]. */
    var schedule: (() -> Unit)? = null

    /** A file that was kept is given up: the server refused it, or a week went by. [takeGivenUp] says which. */
    var onGivenUp: (suspend () -> Unit)? = null

    /** Of what [takeGivenUp] named in this process. */
    private val told: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Under way in this process. [resume] leaves them alone. */
    private val active = MutableStateFlow(emptySet<String>())

    /** False when it is under way already. */
    private fun begin(name: String): Boolean = name !in active.getAndUpdate { it + name }

    private fun end(name: String) = active.update { it - name }

    @Serializable
    private data class Header(
        val owner: String,
        val record: String?,
        val key: String,
        val keptAt: WireDate,
        val filename: String,
        val mimeType: String,
        val title: String?,
        val kind: DocumentKind?,
        val documentDate: String?,
        val episodeIds: List<String>,
        val defersAIRead: Boolean,
    )

    /** Runs [send] with the key of this upload, for the record on the screen now. The file is kept until it ends, one way or the other. */
    suspend fun <Outcome> keeping(draft: DocumentUploadDraft, send: suspend (IdempotencyKey) -> Outcome): Outcome {
        val key = IdempotencyKey()
        val record = selectedRecord()
        val name = "${UUID.randomUUID()}$suffix"
        begin(name)
        // Around the keeping as well: who leaves while the file is being sealed takes it back too.
        try {
            keep(name, draft, key, record)
            schedule?.invoke()
            return withContext(RequestRecordBinding(record)) { send(key) }
        } finally {
            withContext(NonCancellable) { forget(name) }
        }
    }

    /** When it cannot be kept, the upload goes on without. */
    private suspend fun keep(name: String, draft: DocumentUploadDraft, key: IdempotencyKey, record: String?) = withContext(dispatcher) {
        val owner = currentOwner() ?: return@withContext
        val header = Header(
            owner, record, key.raw, HLClock.now(), draft.filename, draft.mimeType, draft.title, draft.kind, draft.documentDate, draft.episodeIds,
            draft.defersAIRead,
        )
        if (tryOrNull { write(name, header, draft.data) } == null) HLLog.storage.warning("Document upload not kept, it goes on without")
    }

    private fun write(name: String, header: Header, data: ByteString) {
        val folder = directory ?: return
        val seal = cipher ?: return
        folder.mkdirs()
        val head = encodeJSON(header)
        val plain = Buffer().writeInt(head.size).write(head).write(data).readByteString()
        // Under another name first: half a file is never found.
        val part = File(folder, "$name$partSuffix")
        part.writeBytes(seal.encrypt(plain).toByteArray())
        check(part.renameTo(File(folder, name)))
    }

    private suspend fun forget(name: String) = withContext(dispatcher) {
        directory?.let { folder -> listOf(name, "$name$partSuffix").forEach { File(folder, it).delete() } }
        end(name)
    }

    /**
     * For the job of the system. Android freezes an app soon after it was left,
     * and its connections with it, but not while a job of the app runs. So the
     * job first waits for what is under way here, and then takes up what an
     * earlier process left behind.
     */
    suspend fun finish(): Boolean {
        active.first { it.isEmpty() }
        return resume()
    }

    private enum class Outcome { settled, later, notOurs }

    /** Sends what an earlier process left behind. False when something is still left for later. What belongs to another account or record waits for that one. */
    suspend fun resume(): Boolean {
        val names = withContext(dispatcher) {
            val all = directory?.list().orEmpty().toList()
            // Half a file of a process that ended while it wrote.
            all.filter { it.endsWith(partSuffix) && it.substringBefore('.') + suffix !in active.value }.forEach { File(directory, it).delete() }
            all.filter { it.endsWith(suffix) }
        }
        var isDone = true
        for (name in names) {
            if (!begin(name)) {
                isDone = false
                continue
            }
            var outcome = Outcome.later
            try {
                outcome = send(name)
            } finally {
                withContext(NonCancellable) { if (outcome == Outcome.settled) forget(name) else end(name) }
            }
            if (outcome == Outcome.later) isDone = false
        }
        return isDone
    }

    private suspend fun send(name: String): Outcome {
        val (header, data) = try {
            withContext(dispatcher) { open(File(checkNotNull(directory), name)) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // No answer about the key is not "no key".
            return if (error is CipherError.KeyUnavailable) Outcome.later else Outcome.settled
        }
        // Nobody else's file is sent, and nobody else's thrown away.
        if (header.owner != currentOwner()) return Outcome.notOurs
        if (HLClock.now().timeIntervalSince(header.keptAt) > longestWait) return giveUp(name, header)
        // Only into the record it was meant for. It waits until that one is on the screen again.
        if (header.record != selectedRecord()) return Outcome.notOurs
        val draft = DocumentUploadDraft(
            data, header.filename, header.mimeType, header.title, header.kind, header.documentDate, header.episodeIds, header.defersAIRead,
        )
        return try {
            withContext(RequestOwnerBinding(header.owner) + RequestRecordBinding(header.record)) {
                repository.upload(draft, usage = null, idempotencyKey = IdempotencyKey(header.key))
            }
            Outcome.settled
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: DocumentUploadDuplicate) {
            Outcome.settled
        } catch (error: Exception) {
            when (error) {
                is DocumentUploadError.FileTooLarge, is DocumentUploadError.QuotaExceeded, is DocumentUploadError.UnsupportedType -> giveUp(name, header)
                is DocumentUploadError.Generic -> when (error.status ?: 0) {
                    // Stored, only the answer could not be read.
                    in 200..299 -> Outcome.settled
                    408, 425 -> Outcome.later
                    // The same file gets the same answer. A 401 and a 429 have errors of their own.
                    in 400..499 -> giveUp(name, header)
                    else -> Outcome.later
                }
                else -> if (DocumentsRepository.isModuleDisabled(error)) giveUp(name, header) else Outcome.later
            }
        }
    }

    /** The file goes, what it was called stays until the person has heard of it. */
    private suspend fun giveUp(name: String, header: Header): Outcome {
        HLLog.storage.warning("Document upload given up")
        withContext(dispatcher) { tryOrNull { write(name.removeSuffix(suffix) + givenUpSuffix, header, ByteString.EMPTY) } }
        onGivenUp?.invoke()
        return Outcome.settled
    }

    /**
     * The names of the files that were given up and not named before in this
     * process. A job of the system gives up while nobody looks, and its process
     * ends soon after. So they are forgotten only when the app [isInFront], and
     * named again after the next start until then.
     */
    suspend fun takeGivenUp(isInFront: Boolean): List<String> = withContext(dispatcher) {
        directory?.listFiles().orEmpty().filter { it.name.endsWith(givenUpSuffix) }.mapNotNull { file ->
            val header = tryOrNull { open(file).first }?.takeIf { it.owner == currentOwner() } ?: return@mapNotNull null
            val isNew = told.add(file.name)
            if (isInFront) file.delete()
            header.filename.takeIf { isNew }
        }
    }

    private fun open(file: File): Pair<Header, ByteString> {
        val plain = Buffer().write(checkNotNull(cipher).decrypt(file.readBytes().toByteString()))
        val header = decodeJSON<Header>(plain.readByteArray(plain.readInt().toLong()))
        return header to plain.readByteString()
    }

    /** Signed out: nothing of the account stays. */
    suspend fun clear() = withContext(dispatcher) {
        directory?.listFiles()?.forEach { it.delete() }
        Unit
    }

    companion object {
        private const val suffix = ".upload"
        private const val partSuffix = ".part"
        private const val givenUpSuffix = ".givenup"

        /** What a file that was given up is called among the writes that were. */
        const val discardKind = "uploadDocument"

        /** Seconds. The same week the outbox gives a write. */
        private const val longestWait = 7.0 * 24 * 60 * 60
    }
}
