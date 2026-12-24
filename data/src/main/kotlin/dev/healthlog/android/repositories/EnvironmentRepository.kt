package dev.healthlog.android.repositories

import dev.healthlog.android.models.environment.EnvironmentOverviewDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

class EnvironmentRepository(private val api: APIClientProtocol) {
    suspend fun overview(): EnvironmentOverviewDTO = api.send(APIRequest.get<EnvironmentOverviewDTO>("/api/environment"))

    companion object {
        /** The module is off. */
        fun isEnvironmentDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == "environment"
            is HLError.Server -> error.status == 403 && (error.code == null || error.code == "module.disabled")
            else -> false
        }
    }
}
