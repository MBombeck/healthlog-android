package dev.healthlog.android.repositories

import dev.healthlog.android.models.NutrientWaterWriteRequestDTO
import kotlinx.serialization.Serializable

/** Swift nests this in `OutboxQueue.Payloads`; Kotlin cannot from another file. */
object NutrientOutboxPayloads {
    @Serializable
    data class LogNutrientWater(val body: NutrientWaterWriteRequestDTO)
}
