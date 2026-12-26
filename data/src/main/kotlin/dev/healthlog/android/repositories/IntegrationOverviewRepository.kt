package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntegrationOverview
import dev.healthlog.android.models.ListedConnections
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

class IntegrationOverviewRepository(private val api: APIClientProtocol) {
    suspend fun overview(): IntegrationOverview = api.send(APIRequest.get<IntegrationOverview>(path))

    /** The connections a server without the overview lists. */
    suspend fun listedConnections(): ListedConnections = api.send(APIRequest.get<ListedConnections>("/api/integrations/status"))

    companion object {
        const val path = "/api/integrations/overview"
    }
}
