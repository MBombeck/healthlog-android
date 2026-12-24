package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

// The illness half of `OutboxReplayService+LabsIllness.swift`.

/** Repeats a write about an episode, a logged day or a symptom. The answer is the id a new episode got, for the rows that wait for it. */
internal suspend fun OutboxReplayService.dispatchIllness(op: OutboxQueue.Operation): String? {
    val illnessRepo = illnessRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: illnessRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.CreateIllnessEpisode>(op)
            return illnessRepo.replayCreateEpisode(p.body, idempotencyKey = key)
        }
        OutboxKind.updateIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.UpdateIllnessEpisode>(op)
            illnessRepo.replayUpdateEpisode(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.DeleteIllnessEpisode>(op)
            illnessRepo.replayDeleteEpisode(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        OutboxKind.restoreIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.RestoreIllnessEpisode>(op)
            illnessRepo.replayRestore(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        OutboxKind.resolveIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.ResolveIllnessEpisode>(op)
            illnessRepo.replayResolveEpisode(id = resolveEntityId(p.id, op), resolvedAt = p.resolvedAt, idempotencyKey = key)
        }
        OutboxKind.upsertIllnessDayLog -> {
            val p = decode<IllnessOutboxPayloads.UpsertIllnessDayLog>(op)
            illnessRepo.replayUpsertDayLog(episodeId = resolveEntityId(p.episodeId, op), p.body, idempotencyKey = key)
        }
        OutboxKind.createSymptomEvent -> {
            val p = decode<IllnessOutboxPayloads.CreateSymptomEvent>(op)
            illnessRepo.replayCreateSymptomEvent(p.body, idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}
// omitted: dispatchLabs: the labs half comes with its area
