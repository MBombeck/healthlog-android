package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

/** The key of the row is the id of the check-in, so the server stores it once however often it is sent. */
internal suspend fun OutboxReplayService.dispatchMentalHealth(op: OutboxQueue.Operation) {
    val repo = mentalHealthRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: mentalHealthRepo unwired")
    val p = decode<CreateMentalHealthAssessment>(op)
    repo.replaySubmit(p.body, idempotencyKey = op.idempotencyKey)
}
