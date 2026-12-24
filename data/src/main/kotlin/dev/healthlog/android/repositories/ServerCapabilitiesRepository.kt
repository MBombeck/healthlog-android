package dev.healthlog.android.repositories

import dev.healthlog.android.models.ServerCapabilities
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

class ServerCapabilitiesRepository(private val api: APIClientProtocol) {
    suspend fun fetch(): ServerCapabilities = api.send(APIRequest.get<ServerCapabilities>("/api/meta/capabilities"))
}
