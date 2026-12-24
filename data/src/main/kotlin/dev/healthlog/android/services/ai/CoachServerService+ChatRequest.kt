package dev.healthlog.android.services.ai

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** The body of `POST /api/insights/chat`. What is not set is left out. */
@Serializable(with = ChatRequestBody.Serializer::class)
data class ChatRequestBody(
    val conversationId: String?,
    val message: String,
    /** Left out for a language an older server does not know: it finds it out itself. */
    val locale: String?,
    val scope: CoachScopeWire? = null,
    /** What a card put into the field before the first turn. */
    val prefill: String? = null,
    /** The answer to a proposal. It goes out under the name of what was proposed. */
    val decision: CoachServerService.TurnDecision? = null,
) {
    internal object Serializer : HandWrittenCodable<ChatRequestBody>("ChatRequestBody") {
        override fun init(c: KeyedDecodingContainer): ChatRequestBody = throw SerializationException("ChatRequestBody is only written")

        override fun encode(value: ChatRequestBody, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.conversationId, "conversationId")
            c.encode(value.message, "message")
            c.encodeIfPresent(value.locale, "locale")
            c.encodeIfPresent(value.scope, "scope")
            c.encodeIfPresent(value.prefill, "prefill")
            when (val decision = value.decision) {
                is CoachServerService.TurnDecision.Memory -> c.encode(decision.answer, "memoryDecision")
                is CoachServerService.TurnDecision.Plan -> c.encode(decision.answer, "planDecision")
                null -> Unit
            }
        }
    }
}
