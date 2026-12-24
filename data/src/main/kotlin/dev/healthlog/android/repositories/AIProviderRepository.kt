package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.models.AIProviderUpdate
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable

/** The AI provider of the account, `/api/user/ai-provider`. Swift declares it in `DashboardRepository.swift`. */
class AIProviderRepository(private val api: APIClientProtocol) {
    suspend fun config(): AIProviderConfig = api.send(APIRequest.get<AIProviderConfig>("/api/user/ai-provider"))

    /** The answer only says that it was written, so the state is read again. */
    suspend fun update(patch: AIProviderUpdate): AIProviderConfig {
        api.send(APIRequest.patch<UpdateResponse, _>("/api/user/ai-provider", patch))
        return config()
    }

    @Serializable
    internal data class UpdateResponse(val updated: Boolean? = null)
}
