package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachConversationDetailDTO
import dev.healthlog.android.models.CoachConversationsPageDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse

/** Earlier conversations with the coach. They lie on the server alone. */
class CoachConversationHistoryRepository(private val api: APIClientProtocol) {
    /** [cursor] is the last one of the page before. */
    suspend fun list(cursor: String? = null, limit: Int? = null): CoachConversationsPageDTO {
        val query = listOfNotNull(cursor?.let { "cursor" to it }, limit?.let { "limit" to "$it" })
        return api.send(APIRequest.get<CoachConversationsPageDTO>("/api/insights/chat", query = query))
    }

    suspend fun detail(id: String): CoachConversationDetailDTO = api.send(APIRequest.get<CoachConversationDetailDTO>("/api/insights/chat/$id"))

    suspend fun deleteConversation(id: String) {
        api.send(APIRequest.delete<EmptyResponse>("/api/insights/chat/$id"))
    }
}
