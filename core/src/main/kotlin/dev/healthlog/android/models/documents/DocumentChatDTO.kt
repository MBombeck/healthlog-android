package dev.healthlog.android.models.documents

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable

// Questions about one document. The answer rests on its text alone, so only a
// document that can be searched can be asked. It comes piece by piece; a
// failure on the way is a piece as well, the status is 200 either way.

/** Without a [conversationId] a new conversation begins. */
@Serializable
data class DocumentChatRequest(val message: String, val conversationId: String? = null, val locale: String? = null)

enum class DocumentChatMessageRole(override val rawValue: String) : RawRepresentable {
    user("user"),
    assistant("assistant"),
    ;

    companion object {
        fun of(wire: String?): DocumentChatMessageRole = entries.fromRawValue(wire) ?: assistant
    }
}

@Serializable(with = DocumentChatMessageDTO.Serializer::class)
data class DocumentChatMessageDTO(val id: String, val role: DocumentChatMessageRole, val content: String, val createdAt: String) {
    internal object Serializer : HandWrittenCodable<DocumentChatMessageDTO>("DocumentChatMessageDTO") {
        override fun init(c: KeyedDecodingContainer) = DocumentChatMessageDTO(
            id = c.decodeIfPresent<String>("id") ?: UUID.randomUUID().toString().uppercase(Locale.ROOT),
            role = DocumentChatMessageRole.of(wire = c.decodeIfPresent<String>("role")),
            content = c.decodeIfPresent<String>("content") ?: "",
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
        )
    }
}

/** One conversation, the oldest message first. */
@Serializable(with = DocumentChatDetail.Serializer::class)
data class DocumentChatDetail(val id: String, val title: String, val messages: List<DocumentChatMessageDTO>) {
    internal object Serializer : HandWrittenCodable<DocumentChatDetail>("DocumentChatDetail") {
        override fun init(c: KeyedDecodingContainer) = DocumentChatDetail(
            id = c.decodeIfPresent<String>("id") ?: "",
            title = c.decodeIfPresent<String>("title") ?: "",
            messages = c.decodeIfPresent<List<DocumentChatMessageDTO>>("messages").orEmpty(),
        )
    }
}

@Serializable(with = DocumentChatConversation.Serializer::class)
data class DocumentChatConversation(val id: String, val title: String, val updatedAt: String, val messageCount: Int) {
    internal object Serializer : HandWrittenCodable<DocumentChatConversation>("DocumentChatConversation") {
        override fun init(c: KeyedDecodingContainer) = DocumentChatConversation(
            id = c.decodeIfPresent<String>("id") ?: "",
            title = c.decodeIfPresent<String>("title") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            messageCount = c.flexInt("messageCount")?.toInt() ?: 0,
        )
    }
}

/** The conversations about a document, the newest first. */
@Serializable(with = DocumentChatList.Serializer::class)
data class DocumentChatList(val conversations: List<DocumentChatConversation>) {
    internal object Serializer : HandWrittenCodable<DocumentChatList>("DocumentChatList") {
        override fun init(c: KeyedDecodingContainer) =
            DocumentChatList(conversations = c.decodeIfPresent<List<DocumentChatConversation>>("conversations").orEmpty())
    }
}

/** One conversation when it was asked for by its id, else the list. */
@Serializable(with = DocumentChatHistory.Serializer::class)
sealed interface DocumentChatHistory {
    data class Detail(val value: DocumentChatDetail) : DocumentChatHistory
    data class List(val value: DocumentChatList) : DocumentChatHistory

    val conversations: kotlin.collections.List<DocumentChatConversation>
        get() = (this as? List)?.value?.conversations.orEmpty()

    val detail: DocumentChatDetail?
        get() = (this as? Detail)?.value

    object Serializer : HandWrittenCodable<DocumentChatHistory>("DocumentChatHistory") {
        override fun init(c: KeyedDecodingContainer): DocumentChatHistory = if (c.contains("messages")) {
            Detail(c.json.decodeFromJsonElement(DocumentChatDetail.serializer(), c.values))
        } else {
            List(c.json.decodeFromJsonElement(DocumentChatList.serializer(), c.values))
        }
    }
}

/** A piece of the answer, or its end. An error is thrown as a [DocumentChatError] and never one of these. */
sealed interface DocumentChatStreamToken {
    data class Token(val text: String) : DocumentChatStreamToken
    data class Done(val conversationId: String?, val messageId: String?) : DocumentChatStreamToken
}

sealed class DocumentChatError : Exception() {
    /** The document cannot be searched yet. */
    data object NotIndexed : DocumentChatError() { private fun readResolve(): Any = NotIndexed }

    /** The person has not agreed that a document leaves the server. */
    data object ConsentRequired : DocumentChatError() { private fun readResolve(): Any = ConsentRequired }

    /** The operator switched it off. */
    data object OperatorDisabled : DocumentChatError() { private fun readResolve(): Any = OperatorDisabled }
    data object RecordNotPermitted : DocumentChatError() { private fun readResolve(): Any = RecordNotPermitted }
    data object NoProvider : DocumentChatError() { private fun readResolve(): Any = NoProvider }
    data object LimitReached : DocumentChatError() { private fun readResolve(): Any = LimitReached }
    data class Provider(val code: String) : DocumentChatError()
    data object EmptyReply : DocumentChatError() { private fun readResolve(): Any = EmptyReply }
    data class Decode(val detail: String) : DocumentChatError()
}
