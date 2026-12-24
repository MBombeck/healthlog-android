package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.auth.SessionEntry
import dev.healthlog.android.models.auth.SessionListResponse
import dev.healthlog.android.models.auth.SessionRevokeOthersResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod

class SessionsRepository(private val api: APIClientProtocol) {
    suspend fun list(): List<SessionEntry> = api.send(APIRequest.get<SessionListResponse>("/api/auth/me/sessions")).sessions

    suspend fun revoke(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/auth/me/sessions/$id"))

    suspend fun revokeOthers(keepShareLinks: Boolean = false): SessionRevokeOthersResponse = api.send(
        APIRequest<SessionRevokeOthersResponse>(
            HTTPMethod.delete, "/api/auth/me/sessions", query = if (keepShareLinks) listOf("keepShareLinks" to "1") else emptyList(),
        ),
    )
}
