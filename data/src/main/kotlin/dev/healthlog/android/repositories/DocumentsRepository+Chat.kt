package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.documents.DocumentChatError
import dev.healthlog.android.models.documents.DocumentChatHistory
import dev.healthlog.android.models.documents.DocumentChatRequest
import dev.healthlog.android.models.documents.DocumentChatStreamToken
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable

/** The document cannot be searched yet, so it cannot be asked. */
fun DocumentsRepository.Companion.isNotIndexed(error: Throwable): Boolean =
    error is HLError.Server && error.status == 422 && (error.code == "documents.inbound.notIndexed" || "notIndexed" in error.message)

/** The person has not agreed that a document leaves the server. */
fun DocumentsRepository.Companion.isConsentRequired(error: Throwable): Boolean =
    error is HLError.Server && error.status == 403 && (error.code == "consent.ai.required" || "consent.ai.required" in error.message)

/** One conversation with its messages, or without an id the list of them. */
suspend fun DocumentsRepository.chatHistory(id: String, conversationId: String? = null): DocumentChatHistory = api.send(
    APIRequest.get<DocumentChatHistory>(
        "/api/documents/inbound/$id/chat",
        query = if (conversationId.isNullOrEmpty()) emptyList() else listOf("conversationId" to conversationId),
    ),
)

/**
 * Asks one question and gives the answer piece by piece. A refusal and a
 * failure on the way are thrown as a [DocumentChatError]. The consent is asked
 * for again before every piece. Whoever stops collecting ends the connection.
 */
fun DocumentsRepository.chatStream(
    id: String,
    message: String,
    conversationId: String? = null,
    locale: String? = null,
): Flow<DocumentChatStreamToken> = flow {
    var delivering = false
    try {
        val body = DocumentChatRequest(message = message, conversationId = conversationId, locale = locale)
        val (request, lease) = requestWithExternalAIConsent(documentChat(id = id, body = body))
        val lines = api.streamLines(request)
        validateExternalAIConsent(lease)
        val reading = ChatReading(this) { delivering = it }
        lines.collect { line ->
            validateExternalAIConsent(lease)
            reading.reassembler.feed(line)?.let { reading.handle(it) }
        }
        validateExternalAIConsent(lease)
        reading.reassembler.flush()?.let { reading.handle(it) }
        reading.failure()?.let { throw it }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        // What the reader of the flow throws is its own.
        throw if (delivering || error is DocumentChatError) error else DocumentsRepository.mapStreamOpenError(error)
    }
}

private class ChatReading(private val out: FlowCollector<DocumentChatStreamToken>, private val delivering: (Boolean) -> Unit) {
    val reassembler = DocumentChatSSEReassembler()
    private var sawAnyFrame = false
    private var sawToken = false
    private var providerErrorCode: String? = null

    suspend fun handle(payload: String) {
        val frame = decodeChatFrame(payload) ?: return
        sawAnyFrame = true
        when (frame.type) {
            "token" -> if (!frame.token.isNullOrEmpty()) {
                sawToken = true
                give(DocumentChatStreamToken.Token(frame.token))
            }
            "done" -> give(DocumentChatStreamToken.Done(conversationId = frame.conversationId, messageId = frame.messageId))
            "error" -> providerErrorCode = frame.code ?: frame.message ?: "documents.chat.failed"
        }
    }

    private suspend fun give(token: DocumentChatStreamToken) {
        delivering(true)
        out.emit(token)
        delivering(false)
    }

    fun failure(): DocumentChatError? = when {
        providerErrorCode != null -> DocumentsRepository.mapStreamErrorCode(checkNotNull(providerErrorCode))
        !sawAnyFrame -> DocumentChatError.Decode("no SSE frames in body")
        !sawToken -> DocumentChatError.EmptyReply
        else -> null
    }
}

/** What the server said before the first piece. */
fun DocumentsRepository.Companion.mapStreamOpenError(error: Throwable): Throwable {
    if (error is DocumentAIConsentError || isConsentRequired(error)) return DocumentChatError.ConsentRequired
    if (isNotIndexed(error)) return DocumentChatError.NotIndexed
    return when (aiRefusalKind(error)) {
        DocumentAIRefusalKind.operatorDisabled -> DocumentChatError.OperatorDisabled
        DocumentAIRefusalKind.recordNotPermitted -> DocumentChatError.RecordNotPermitted
        DocumentAIRefusalKind.noProvider -> DocumentChatError.NoProvider
        DocumentAIRefusalKind.unavailable, null -> if (error is HLError.RateLimited) DocumentChatError.LimitReached else error
    }
}

/** What an error piece says. */
fun DocumentsRepository.Companion.mapStreamErrorCode(code: String): DocumentChatError {
    val lowered = code.lowercase()
    return when {
        "budget" in lowered || "rate" in lowered || "limit" in lowered -> DocumentChatError.LimitReached
        code == "documents.inbound.notIndexed" -> DocumentChatError.NotIndexed
        code == "consent.ai.required" -> DocumentChatError.ConsentRequired
        code.startsWith(AIRefusal.operatorDisabledPrefix) -> DocumentChatError.OperatorDisabled
        code == AIRefusal.recordNotPermittedCode -> DocumentChatError.RecordNotPermitted
        code == AIRefusal.providerNoneCode -> DocumentChatError.NoProvider
        else -> DocumentChatError.Provider(code)
    }
}

/** Null for a piece nobody can read, which is passed over. */
private fun decodeChatFrame(payload: String): DocumentChatFrame? =
    payload.trimmingWhitespacesAndNewlines().ifEmpty { null }?.let { json -> tryOrNull { hlJson.decodeFromString(DocumentChatFrame.serializer(), json) } }

@Serializable
private data class DocumentChatFrame(
    val type: String,
    val token: String? = null,
    val conversationId: String? = null,
    val messageId: String? = null,
    val code: String? = null,
    val message: String? = null,
)

/**
 * Puts the `data:` lines of one event together. A new one ends the last as soon
 * as that can be read, because some servers send no blank line between them.
 */
private class DocumentChatSSEReassembler {
    private val dataLines = mutableListOf<String>()

    fun feed(rawLine: String): String? {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty()) return flush()
        // A comment, or another field of the event.
        if (line.startsWith(":") || line.substringBefore(':') != "data") return null
        if (':' !in line) {
            dataLines += ""
            return null
        }
        val completed = if (dataLines.isNotEmpty() && isDecodable(dataLines.joinToString("\n"))) flush() else null
        dataLines += line.substringAfter(':').removePrefix(" ")
        return completed
    }

    fun flush(): String? {
        if (dataLines.isEmpty()) return null
        return dataLines.joinToString("\n").also { dataLines.clear() }
    }

    private fun isDecodable(candidate: String): Boolean = decodeChatFrame(candidate) != null
}

/** One key for one question. It is never sent a second time by itself. */
internal fun documentChat(id: String, body: DocumentChatRequest): APIRequest<ByteArray> = APIRequest<ByteArray>(
    method = HTTPMethod.post,
    path = "/api/documents/inbound/$id/chat",
    body = encodeJSON(body),
    extraHeaders = mapOf("Accept" to "text/event-stream"),
    idempotencyKey = IdempotencyKey(),
    maxRetries = 0,
    streaming = true,
    allowsAuthenticationRecovery = false,
)

// inlined: validateChatLeaseAfterAwait: `validateExternalAIConsent`; the error ends the flow and with it the connection
