package dev.healthlog.android.repositories

import dev.healthlog.android.models.DiabetesFlagDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** Whether the account asked for the tighter glucose bands of people with diabetes. */
class DiabetesRepository(private val api: APIClientProtocol) {
    suspend fun fetch(): DiabetesFlagDTO = api.send(APIRequest.get<DiabetesFlagDTO>(path))

    suspend fun update(hasDiabetes: Boolean): DiabetesFlagDTO =
        api.send(APIRequest.patch<DiabetesFlagDTO, _>(path, DiabetesFlagDTO(hasDiabetes = hasDiabetes)))

    private companion object {
        const val path = "/api/auth/me/diabetes"
    }
}
