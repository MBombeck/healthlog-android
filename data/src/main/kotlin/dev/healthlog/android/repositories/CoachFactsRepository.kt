package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachFactDTO
import dev.healthlog.android.models.CoachFactDeleteResponse
import dev.healthlog.android.models.CoachFactsClearResponse
import dev.healthlog.android.models.CoachFactsListResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** What the coach remembers. Every line of it can be taken away. */
class CoachFactsRepository(private val api: APIClientProtocol) {
    suspend fun list(): List<CoachFactDTO> = api.send(APIRequest.get<CoachFactsListResponse>("/api/insights/coach/facts")).facts

    /** False for one that is gone already. */
    suspend fun forget(id: String): Boolean = api.send(APIRequest.delete<CoachFactDeleteResponse>("/api/insights/coach/facts/$id")).deleted

    suspend fun forgetAll(): Int = api.send(APIRequest.delete<CoachFactsClearResponse>("/api/insights/coach/facts")).cleared
}
