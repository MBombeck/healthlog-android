package dev.healthlog.android.repositories

import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.ThresholdsUpdatePayload
import dev.healthlog.android.models.UserThresholdsResponseDTO
import dev.healthlog.android.models.UserThresholdsUpdateEchoDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** The targets of a person. What was read is kept for five minutes and stands in for a read that failed. An actor in Swift. */
class UserThresholdsRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    /** Seconds. */
    private val cacheTTL: Double = 300.0,
    private val clock: () -> Instant = { HLClock.now() },
) {
    private class Held(val payload: UserThresholdsResponseDTO, val at: Instant)

    @Volatile
    private var held: Held? = null

    suspend fun fetch(): UserThresholdsResponseDTO {
        held?.takeIf { clock().timeIntervalSince(it.at) < cacheTTL }?.let { return it.payload }
        return try {
            api.send(APIRequest.get<UserThresholdsResponseDTO>(path)).also { held = Held(it, clock()) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val stale = held ?: throw error
            HLLog.api.warning("UserThresholdsRepository.fetch failed; returning what is held: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
            stale.payload
        }
    }

    /** Only what changed. Answers with all the person's own. */
    suspend fun update(patch: ThresholdsUpdatePayload, idempotencyKey: IdempotencyKey = IdempotencyKey()): UserThresholdsUpdateEchoDTO {
        val op = OutboxQueue.Operation(
            kind = OutboxKind.updateThresholds,
            payload = OutboxQueue.Payloads.encode(ThresholdOutboxPayloads.UpdateThresholds(patch)),
            idempotencyKey = idempotencyKey.raw,
        )
        return outbox.writeAhead(op) { put(patch, idempotencyKey) }
    }

    suspend fun replayUpdate(patch: ThresholdsUpdatePayload, idempotencyKey: String): UserThresholdsUpdateEchoDTO =
        put(patch, IdempotencyKey(idempotencyKey))

    /** Back to what the server would take. For one metric; all at once needs a word of consent and is not offered. */
    suspend fun reset(metric: ThresholdMetric): UserThresholdsUpdateEchoDTO =
        api.send(APIRequest<UserThresholdsUpdateEchoDTO>(method = HTTPMethod.delete, path = path, query = listOf("metric" to metric.rawValue)))
            .also { invalidateCache() }

    /** Every account begins without the answers of the one before. */
    fun invalidateCache() {
        held = null
    }

    private suspend fun put(patch: ThresholdsUpdatePayload, idempotencyKey: IdempotencyKey): UserThresholdsUpdateEchoDTO =
        api.send(APIRequest.put<UserThresholdsUpdateEchoDTO, _>(path, patch, idempotencyKey = idempotencyKey)).also { invalidateCache() }

    private companion object {
        const val path = "/api/user/thresholds"
    }
}

/** Swift nests this in `OutboxQueue.Payloads`. */
object ThresholdOutboxPayloads {
    @Serializable
    data class UpdateThresholds(val patch: ThresholdsUpdatePayload)
}

// omitted: encoder: hlJson writes every body
