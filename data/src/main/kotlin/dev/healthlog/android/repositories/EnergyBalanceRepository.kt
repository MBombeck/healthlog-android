package dev.healthlog.android.repositories

import dev.healthlog.android.models.EnergyBalanceDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

/** The balance of energy. Read when the page opens and on a pull, and kept nowhere. */
class EnergyBalanceRepository(private val api: APIClientProtocol) {
    suspend fun read(days: Int = windowDays): EnergyBalanceDTO = api.send(
        APIRequest.get<EnergyBalanceDTO>("/api/nutrients/energy-balance", query = listOf("days" to "${days.coerceIn(allowedDays)}")),
    )

    companion object {
        const val windowDays = 30
        val allowedDays: IntRange = 7..90

        /** Switched off, or a server without it: no card, and no error. */
        fun hidesCard(error: Throwable): Boolean =
            NutrientReadRepository.isNutrientsDisabled(error) || (error as? HLError.Server)?.hasNoRoute == true
    }
}

// omitted: clamped: stands in `read`
