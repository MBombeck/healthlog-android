package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

// The illness half of `OutboxReplayService+LabsIllness.swift`.

/** Repeats a write about an episode, a logged day or a symptom. */
internal suspend fun OutboxReplayService.dispatchIllness(op: OutboxQueue.Operation) {
    val illnessRepo = illnessRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: illnessRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.CreateIllnessEpisode>(op)
            illnessRepo.replayCreateEpisode(p.body, idempotencyKey = key)
        }
        OutboxKind.updateIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.UpdateIllnessEpisode>(op)
            illnessRepo.replayUpdateEpisode(id = p.id, p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.DeleteIllnessEpisode>(op)
            illnessRepo.replayDeleteEpisode(id = p.id, idempotencyKey = key)
        }
        OutboxKind.restoreIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.RestoreIllnessEpisode>(op)
            illnessRepo.replayRestore(id = p.id, idempotencyKey = key)
        }
        OutboxKind.resolveIllnessEpisode -> {
            val p = decode<IllnessOutboxPayloads.ResolveIllnessEpisode>(op)
            illnessRepo.replayResolveEpisode(id = p.id, resolvedAt = p.resolvedAt, idempotencyKey = key)
        }
        OutboxKind.upsertIllnessDayLog -> {
            val p = decode<IllnessOutboxPayloads.UpsertIllnessDayLog>(op)
            illnessRepo.replayUpsertDayLog(episodeId = p.episodeId, p.body, idempotencyKey = key)
        }
        OutboxKind.createSymptomEvent -> {
            val p = decode<IllnessOutboxPayloads.CreateSymptomEvent>(op)
            illnessRepo.replayCreateSymptomEvent(p.body, idempotencyKey = key)
        }
        else -> Unit
    }
}
// omitted: dispatchLabs: the labs half comes with its area
