package dev.healthlog.android.repositories

import dev.healthlog.android.models.AnamnesisFactCorrection
import dev.healthlog.android.models.AnamnesisFactCreate
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.AnamnesisFactsPayload
import dev.healthlog.android.models.RemovedAnamnesisFact
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.coroutines.CancellationException

/** `/api/anamnesis/facts`. Every failure leaves here as an [AnamnesisFactFailure]. */
class AnamnesisRepository(private val api: APIClientProtocol) {
    suspend fun facts(): AnamnesisFactsPayload = mapping { api.send(APIRequest.get<AnamnesisFactsPayload>(basePath)) }

    /** The first answer of a kind. */
    suspend fun create(kind: AnamnesisFactKind, value: AnamnesisFactValue): AnamnesisFactRevision {
        if (!kind.allows(value)) throw AnamnesisFactFailure.InvalidValue
        return mapping { api.send(APIRequest.post<AnamnesisFactRevision, _>(basePath, AnamnesisFactCreate(kind = kind, value = value))) }
    }

    /** Another answer. The id of the current one is the token. */
    suspend fun correct(revisionId: String, kind: AnamnesisFactKind, to: AnamnesisFactValue): AnamnesisFactRevision {
        if (!kind.allows(to)) throw AnamnesisFactFailure.InvalidValue
        return mapping { api.send(APIRequest.patch<AnamnesisFactRevision, _>("$basePath/$revisionId", AnamnesisFactCorrection(value = to))) }
    }

    /** Closes the current answer without a new one. */
    suspend fun remove(revisionId: String): RemovedAnamnesisFact = mapping { api.send(APIRequest.delete<RemovedAnamnesisFact>("$basePath/$revisionId")) }

    private suspend fun <T> mapping(work: suspend () -> T): T = try {
        work()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        throw AnamnesisFactFailure.from(error)
    }

    private companion object {
        const val basePath = "/api/anamnesis/facts"
    }
}
