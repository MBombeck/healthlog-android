package dev.healthlog.android.repositories

import dev.healthlog.android.models.DawarichIntegrationPayload
import dev.healthlog.android.models.IntegrationOverview
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

class IntegrationOverviewRepository(private val api: APIClientProtocol) {
    suspend fun overview(): IntegrationOverview = api.send(APIRequest.get<IntegrationOverview>(path))

    /** From `MovementRepository.swift`: Dawarich has no page in the app, only this line. */
    suspend fun integrationEntry(): DawarichIntegrationPayload.Entry? =
        api.send(APIRequest.get<DawarichIntegrationPayload>("/api/integrations/status")).dawarich

    companion object {
        const val path = "/api/integrations/overview"
    }
}
