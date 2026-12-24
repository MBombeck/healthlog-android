package dev.healthlog.android.repositories

import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDailySeriesDTO
import dev.healthlog.android.models.NutrientOverviewDTO
import dev.healthlog.android.models.NutrientTargetsDTO
import dev.healthlog.android.models.NutrientTargetsPatchDTO
import dev.healthlog.android.models.NutrientWaterWriteMode
import dev.healthlog.android.models.NutrientWaterWriteRequestDTO
import dev.healthlog.android.models.NutrientWaterWriteResponseDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import java.time.Instant

/** What the server holds of nutrients. Nothing is kept here; only the water button goes through the outbox. An actor in Swift. */
class NutrientReadRepository(private val api: APIClientProtocol, private val outbox: OutboxQueue) {
    // MARK: - Reads

    suspend fun overview(days: Int = 14): NutrientOverviewDTO =
        api.send(APIRequest.get<NutrientOverviewDTO>("/api/nutrients", query = listOf("days" to "$days")))

    /** 90 days at most. */
    suspend fun dailySeries(nutrient: NutrientCode, days: Int = 30): NutrientDailySeriesDTO = api.send(
        APIRequest.get<NutrientDailySeriesDTO>("/api/nutrients/daily", query = listOf("nutrient" to nutrient.rawValue, "days" to "$days")),
    )

    // MARK: - Personal targets

    suspend fun targets(): NutrientTargetsDTO = api.send(APIRequest.get<NutrientTargetsDTO>("/api/nutrients/targets"))

    /** Answers with all of them. Never waits in the outbox: the editor says when it failed. */
    suspend fun updateTargets(patch: NutrientTargetsPatchDTO): NutrientTargetsDTO =
        api.send(APIRequest.patch<NutrientTargetsDTO, _>("/api/nutrients/targets", patch))

    // MARK: - Water quick-add

    /**
     * Always names the day of the tap. Without it the server files the write
     * under the day it arrives on, and one that waited over midnight would land
     * on the next.
     */
    suspend fun quickAddWater(
        amountMl: Double,
        mode: NutrientWaterWriteMode,
        day: String? = null,
        capturedAt: Instant = HLClock.now(),
    ): NutrientWaterWriteResponseDTO {
        val body = NutrientWaterWriteRequestDTO(amountMl = amountMl, mode = mode, day = day ?: ProfileDay.key(capturedAt, ProfileDay.timeZone))
        val key = IdempotencyKey()
        val op = OutboxQueue.Operation(
            kind = OutboxKind.logNutrientWater,
            payload = OutboxQueue.Payloads.encode(NutrientOutboxPayloads.LogNutrientWater(body)),
            idempotencyKey = key.raw,
        )
        return outbox.writeAhead(op) { send(body, idempotencyKey = key) }
    }

    suspend fun replayWaterQuickAdd(body: NutrientWaterWriteRequestDTO, idempotencyKey: String): NutrientWaterWriteResponseDTO =
        send(body, idempotencyKey = IdempotencyKey(idempotencyKey))

    private suspend fun send(body: NutrientWaterWriteRequestDTO, idempotencyKey: IdempotencyKey): NutrientWaterWriteResponseDTO =
        api.send(APIRequest.post<NutrientWaterWriteResponseDTO, _>("/api/nutrients/water", body, idempotencyKey = idempotencyKey))

    companion object {
        /** The area is switched off. A 403 without a word means nothing else on these routes. */
        fun isNutrientsDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == "nutrients"
            is HLError.Server -> error.status == 403 && (error.code == null || error.code == "module.disabled")
            else -> false
        }
    }
}

// omitted: encoder: hlJson writes every body
// inlined: writeAhead: stands in `quickAddWater`, the only write that waits
