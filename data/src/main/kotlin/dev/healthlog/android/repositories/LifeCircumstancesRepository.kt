package dev.healthlog.android.repositories

import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.models.lifecircumstances.LifeFactWireValue
import dev.healthlog.android.models.lifecircumstances.LifeFactWrite
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** The life circumstances: the read, the answers, their switches for the AI, and "still true". */
class LifeCircumstancesRepository(internal val api: APIClientProtocol) {
    suspend fun load(): LifeCircumstances = api.send(APIRequest.get<LifeCircumstances>(readPath))

    /** The state the switches for the AI are written against. Null when it cannot be read: then they go without. */
    suspend fun aiSectionsToken(): String? = tryOrNull { api.send(APIRequest.get<AboutMeToken>(aboutMePath)).updatedAt }

    suspend fun apply(write: LifeFactWrite) {
        try {
            when (write) {
                is LifeFactWrite.Create ->
                    api.send(APIRequest.post<EmptyResponse, _>(factsPath, FactCreate(kind = write.kind.rawValue, value = write.value, validFrom = write.validFrom)))
                is LifeFactWrite.Correct ->
                    api.send(APIRequest.patch<EmptyResponse, _>("$factsPath/${write.revisionID}", FactCorrection(value = write.value, validFrom = write.validFrom)))
                is LifeFactWrite.Remove -> api.send(APIRequest.delete<EmptyResponse>("$factsPath/${write.revisionID}"))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            throw AnamnesisFactFailure.from(error)
        }
    }

    /** Answers the new state. */
    suspend fun setAISections(sections: Map<String, Boolean>, baseUpdatedAt: String?): String? =
        api.send(APIRequest.patch<AISectionsResult, _>(aiSectionsPath, AISectionsPatch(sections = sections, baseUpdatedAt = baseUpdatedAt))).updatedAt

    suspend fun confirm(section: LifeSectionKey) {
        api.send(APIRequest.post<EmptyResponse, _>(confirmPath, ConfirmBody(section = section.rawValue)))
    }

    /** Without a day the answer holds from now on. */
    @Serializable
    internal data class FactCreate(val kind: String, val value: LifeFactWireValue, val validFrom: String? = null)

    @Serializable
    internal data class FactCorrection(val value: LifeFactWireValue, val validFrom: String? = null)

    /** An unknown state is left out: null would be refused. */
    @Serializable
    internal data class AISectionsPatch(val sections: Map<String, Boolean>, val baseUpdatedAt: String? = null)

    @Serializable
    internal data class AISectionsResult(val updatedAt: String? = null)

    @Serializable
    internal data class ConfirmBody(val section: String)

    @Serializable
    internal data class AboutMeToken(val updatedAt: String? = null)

    companion object {
        internal const val readPath = "/api/anamnesis/life-circumstances"
        internal const val factsPath = "/api/anamnesis/facts"
        internal const val aiSectionsPath = "/api/anamnesis/life-circumstances/ai-sections"
        internal const val confirmPath = "/api/anamnesis/life-circumstances/confirm"
        internal const val aboutMePath = "/api/coach/about-me"
        internal const val auditCPath = "/api/anamnesis/audit-c"
    }
}
