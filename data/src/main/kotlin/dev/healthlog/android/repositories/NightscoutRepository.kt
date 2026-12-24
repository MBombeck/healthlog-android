package dev.healthlog.android.repositories

import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.ManualSyncResult
import dev.healthlog.android.models.NightscoutStatus
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable

class NightscoutRepository(private val api: APIClientProtocol) {
    @Serializable
    class ConnectBody(val url: String, val token: String, val allowPrivateHost: Boolean)

    suspend fun status(): NightscoutStatus = api.send(APIRequest.get<NightscoutStatus>("/api/nightscout/status"))

    suspend fun connect(url: String, token: String, allowPrivateHost: Boolean) =
        api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/nightscout/connect", ConnectBody(url, token, allowPrivateHost)))

    suspend fun disconnect() = api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/nightscout/disconnect", EmptyBody()))

    suspend fun sync(): ManualSyncResult = api.send(APIRequest.post<ManualSyncResult, _>("/api/nightscout/sync", EmptyBody(), maxRetries = 0))

    suspend fun test(): ConnectionTestResult = api.send(APIRequest.post<ConnectionTestResult, _>("/api/nightscout/test", EmptyBody()))
}
