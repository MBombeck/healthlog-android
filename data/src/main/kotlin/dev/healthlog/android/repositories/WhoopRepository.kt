package dev.healthlog.android.repositories

import dev.healthlog.android.models.BYOCredentialsBody
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.WhoopResumeResult
import dev.healthlog.android.models.WhoopStatus
import dev.healthlog.android.models.WhoopTestResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable

class WhoopRepository(private val api: APIClientProtocol) {
    @Serializable
    internal class SyncBody(val fullSync: Boolean)

    suspend fun status(): WhoopStatus = api.send(APIRequest.get<WhoopStatus>("/api/whoop/status"))

    suspend fun saveCredentials(clientId: String, clientSecret: String) =
        api.sendVoid(APIRequest.put<EmptyPayload, _>("/api/whoop/credentials", BYOCredentialsBody(clientId, clientSecret)))

    suspend fun deleteCredentials() = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/whoop/credentials"))

    suspend fun sync(fullSync: Boolean = false) = api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/whoop/sync", SyncBody(fullSync)))

    suspend fun disconnect() = api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/whoop/disconnect", EmptyBody()))

    suspend fun test(): WhoopTestResult = api.send(APIRequest.post<WhoopTestResult, _>("/api/integrations/whoop/test", EmptyBody()))

    suspend fun resume(): WhoopResumeResult = api.send(APIRequest.post<WhoopResumeResult, _>("/api/integrations/whoop/resume", EmptyBody()))
}

// inlined: SaveCredentialsBody: BYOCredentialsBody, the same two fields
// inlined: WhoopStatus, WhoopTestResult, WhoopResumeResult, connected, configured, lastSyncedAt, connectedAt, tokenExpired, tokenExpiresAt, backfillCompleted, scope, health, needsReconnect, ok, latencyMs, resumed, wasParked: models/WhoopStatus.kt in :core
