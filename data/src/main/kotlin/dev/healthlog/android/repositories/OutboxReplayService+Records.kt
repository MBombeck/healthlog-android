package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

/** Repeats a write about an allergy or the family history. The answer is the id a created record got, for the rows that wait for it. */
internal suspend fun OutboxReplayService.dispatchRecords(op: OutboxQueue.Operation): String? {
    val key = op.idempotencyKey
    return when (op.kind) {
        OutboxKind.createAllergy, OutboxKind.updateAllergy, OutboxKind.deleteAllergy ->
            dispatchAllergy(op, allergiesRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: allergiesRepo unwired"), key)
        OutboxKind.createFamilyHistory, OutboxKind.updateFamilyHistory, OutboxKind.deleteFamilyHistory ->
            dispatchFamilyHistory(op, familyHistoryRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: familyHistoryRepo unwired"), key)
        else -> null
    }
}

private suspend fun OutboxReplayService.dispatchAllergy(op: OutboxQueue.Operation, repo: AllergiesRepository, key: String): String? {
    when (op.kind) {
        OutboxKind.createAllergy -> {
            val p = decode<RecordsPayloads.CreateAllergy>(op)
            return repo.replayCreateReturningServerId(p.body, idempotencyKey = key)
        }
        OutboxKind.updateAllergy -> {
            val p = decode<RecordsPayloads.UpdateAllergy>(op)
            repo.replayUpdate(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteAllergy -> {
            val p = decode<RecordsPayloads.DeleteAllergy>(op)
            repo.replayDelete(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}

private suspend fun OutboxReplayService.dispatchFamilyHistory(op: OutboxQueue.Operation, repo: FamilyHistoryRepository, key: String): String? {
    when (op.kind) {
        OutboxKind.createFamilyHistory -> {
            val p = decode<RecordsPayloads.CreateFamilyHistory>(op)
            return repo.replayCreateReturningServerId(p.body, idempotencyKey = key)
        }
        OutboxKind.updateFamilyHistory -> {
            val p = decode<RecordsPayloads.UpdateFamilyHistory>(op)
            repo.replayUpdate(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteFamilyHistory -> {
            val p = decode<RecordsPayloads.DeleteFamilyHistory>(op)
            repo.replayDelete(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}
