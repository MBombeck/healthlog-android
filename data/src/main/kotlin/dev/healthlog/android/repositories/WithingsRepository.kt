package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.WhoopResumeResult
import dev.healthlog.android.models.WithingsStatus
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable

class WithingsRepository(private val api: APIClientProtocol) {
    @Serializable
    internal class SyncBody(val kind: String)

    suspend fun status(): WithingsStatus = api.send(APIRequest.get<WithingsStatus>("/api/withings/status"))

    suspend fun sync(kind: String = "measure") = api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/withings/sync", SyncBody(kind)))

    suspend fun resume() {
        api.send(APIRequest.post<WhoopResumeResult, _>("/api/integrations/withings/resume", EmptyBody()))
    }

    suspend fun disconnect() = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/withings/disconnect"))
}
