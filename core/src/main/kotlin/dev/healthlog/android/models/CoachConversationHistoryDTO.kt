package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.unlessBlank
import kotlinx.serialization.Serializable

/** One conversation in the list of `GET /api/insights/chat`. */
@Serializable(with = CoachConversationSummaryDTO.Serializer::class)
data class CoachConversationSummaryDTO(
    val id: String,
    val title: String,
    val createdAt: String,
    val updatedAt: String,
    val messageCount: Int,
) {
    internal object Serializer : HandWrittenCodable<CoachConversationSummaryDTO>("CoachConversationSummaryDTO") {
        override fun init(c: KeyedDecodingContainer) = CoachConversationSummaryDTO(
            id = c.decode<String>("id"),
            title = c.decodeIfPresent<String>("title") ?: "",
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            messageCount = c.decodeIfPresent<Int>("messageCount") ?: 0,
        )
    }
}

@Serializable(with = CoachConversationsPageDTO.Serializer::class)
data class CoachConversationsPageDTO(
    val conversations: List<CoachConversationSummaryDTO>,
    /** The last one of this page. Null at the end. */
    val nextCursor: String?,
) {
    internal object Serializer : HandWrittenCodable<CoachConversationsPageDTO>("CoachConversationsPageDTO") {
        override fun init(c: KeyedDecodingContainer) = CoachConversationsPageDTO(
            conversations = c.decodeIfPresent<List<CoachConversationSummaryDTO>>("conversations").orEmpty(),
            nextCursor = c.decodeIfPresent<String>("nextCursor"),
        )
    }
}

@Serializable(with = CoachConversationMessageDTO.Serializer::class)
data class CoachConversationMessageDTO(val id: String, val role: CoachChatRole, val content: String, val createdAt: String) {
    internal object Serializer : HandWrittenCodable<CoachConversationMessageDTO>("CoachConversationMessageDTO") {
        override fun init(c: KeyedDecodingContainer): CoachConversationMessageDTO {
            val role = CoachChatRole.entries.fromRawValue(c.decodeIfPresent<String>("role")) ?: CoachChatRole.assistant
            val content = c.decodeIfPresent<String>("content") ?: ""
            return CoachConversationMessageDTO(
                id = c.decode<String>("id"),
                role = role,
                content = if (role == CoachChatRole.assistant) AIEvidenceBlock.stripped(content) else content,
                createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            )
        }
    }
}

/** `GET /api/insights/chat/{id}`: the whole conversation, oldest first. */
@Serializable(with = CoachConversationDetailDTO.Serializer::class)
data class CoachConversationDetailDTO(
    val id: String,
    val title: String,
    val createdAt: String,
    val updatedAt: String,
    val messageCount: Int,
    val messages: List<CoachConversationMessageDTO>,
    /** What the coach folded away of the older turns. */
    val summary: String?,
) {
    internal object Serializer : HandWrittenCodable<CoachConversationDetailDTO>("CoachConversationDetailDTO") {
        override fun init(c: KeyedDecodingContainer): CoachConversationDetailDTO {
            // A stopped answer is stored as an empty one. That is no message.
            val messages = c.decodeIfPresent<List<CoachConversationMessageDTO>>("messages").orEmpty().filter { it.content.unlessBlank() != null }
            return CoachConversationDetailDTO(
                id = c.decode<String>("id"),
                title = c.decodeIfPresent<String>("title") ?: "",
                createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
                updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
                messageCount = c.decodeIfPresent<Int>("messageCount") ?: messages.size,
                messages = messages,
                summary = c.decodeIfPresent<String>("summary"),
            )
        }
    }
}
