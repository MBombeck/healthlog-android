package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

// The labs half of `OutboxReplayService+LabsIllness.swift`.

/** The id the server gave a reading that was created, so a change or a deletion that waits for it finds it. */
internal suspend fun OutboxReplayService.dispatchLabs(op: OutboxQueue.Operation): String? {
    val labsRepo = labsRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: labsRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createLab -> {
            val p = decode<LabsOutboxPayloads.CreateLab>(op)
            return labsRepo.replayCreateLabReturningServerId(p.body, idempotencyKey = key)
        }
        OutboxKind.updateLab -> {
            val p = decode<LabsOutboxPayloads.UpdateLab>(op)
            labsRepo.replayUpdateLab(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteLab -> {
            val p = decode<LabsOutboxPayloads.DeleteLab>(op)
            labsRepo.replayDeleteLab(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        OutboxKind.restoreLabs -> {
            val p = decode<LabsOutboxPayloads.RestoreLabs>(op)
            labsRepo.replayRestoreLabs(ids = p.ids, idempotencyKey = key)
        }
        OutboxKind.createBiomarker -> {
            val p = decode<LabsOutboxPayloads.CreateBiomarker>(op)
            return labsRepo.replayCreateBiomarker(p.body, idempotencyKey = key)
        }
        OutboxKind.updateBiomarker -> {
            val p = decode<LabsOutboxPayloads.UpdateBiomarker>(op)
            labsRepo.replayUpdateBiomarker(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteBiomarker -> {
            val p = decode<LabsOutboxPayloads.DeleteBiomarker>(op)
            labsRepo.replayDeleteBiomarker(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}

// omitted: dispatchIllness: comes with the page of illnesses
