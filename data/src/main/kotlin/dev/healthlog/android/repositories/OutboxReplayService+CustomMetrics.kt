package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

/** Whoever defines a metric and logs its first value without a network has the value waiting under the app's own id of the metric. */
internal suspend fun OutboxReplayService.dispatchCustomMetrics(op: OutboxQueue.Operation): String? {
    val customMetricsRepo = customMetricsRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: customMetricsRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createCustomMetric -> {
            val p = decode<CustomMetricOutboxPayloads.CreateCustomMetric>(op)
            return customMetricsRepo.replayCreateMetricReturningServerId(p.body, idempotencyKey = key)
        }
        OutboxKind.updateCustomMetric -> {
            val p = decode<CustomMetricOutboxPayloads.UpdateCustomMetric>(op)
            customMetricsRepo.replayUpdateMetric(id = resolveEntityId(p.id, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteCustomMetric -> {
            val p = decode<CustomMetricOutboxPayloads.DeleteCustomMetric>(op)
            customMetricsRepo.replayDeleteMetric(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        OutboxKind.createCustomMetricEntry -> {
            val p = decode<CustomMetricOutboxPayloads.CreateCustomMetricEntry>(op)
            val created = customMetricsRepo.replayCreateEntry(metricID = resolveEntityId(p.metricID, op), p.body, idempotencyKey = key)
            p.entryID?.let {
                idRemap[it] = created
                outbox.applyEntityRemap(from = it, to = created)
            }
        }
        OutboxKind.updateCustomMetricEntry -> {
            val p = decode<CustomMetricOutboxPayloads.UpdateCustomMetricEntry>(op)
            customMetricsRepo.replayUpdateEntry(metricID = resolveEntityId(p.metricID, op), entryID = resolveEntityId(p.entryID, op), p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteCustomMetricEntry -> {
            val p = decode<CustomMetricOutboxPayloads.DeleteCustomMetricEntry>(op)
            customMetricsRepo.replayDeleteEntry(metricID = resolveEntityId(p.metricID, op), entryID = resolveEntityId(p.entryID, op), idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}
