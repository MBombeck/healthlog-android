package dev.healthlog.android.repositories

import dev.healthlog.android.models.cycle.CycleDeleteOutcome
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey

/** A delete that asks what it changed. A server that does not know the header answers with nothing. */
internal suspend fun CycleRepository.deleteReportingStarts(path: String, idempotencyKey: IdempotencyKey): CycleDeleteOutcome {
    val (data, _) = api.download(
        APIRequest<ByteArray>(
            HTTPMethod.delete, path, extraHeaders = mapOf("Prefer" to "return=representation"), idempotencyKey = idempotencyKey,
        ),
    )
    return CycleDeleteOutcome.decode(data)
}
