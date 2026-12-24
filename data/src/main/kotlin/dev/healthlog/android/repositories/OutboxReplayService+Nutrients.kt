package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

/** Under the key of the tap, so the server counts a glass once. */
internal suspend fun OutboxReplayService.dispatchNutrients(op: OutboxQueue.Operation) {
    val nutrientReadRepo = nutrientReadRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: nutrientReadRepo unwired")
    when (op.kind) {
        OutboxKind.logNutrientWater -> {
            val p = decode<NutrientOutboxPayloads.LogNutrientWater>(op)
            nutrientReadRepo.replayWaterQuickAdd(p.body, idempotencyKey = op.idempotencyKey)
        }
        else -> Unit
    }
}
