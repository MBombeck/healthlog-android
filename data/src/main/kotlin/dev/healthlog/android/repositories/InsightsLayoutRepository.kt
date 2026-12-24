package dev.healthlog.android.repositories

import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import okio.ByteString.Companion.toByteString

/** The layout of Insights. A change goes through the queue; without a network the last answer stands. */
class InsightsLayoutRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    /** Seconds. */
    private val cacheTTL: Double = 300.0,
    private val clock: () -> Instant = { HLClock.now() },
) {
    @Volatile
    private var cached: Pair<InsightsLayout, Instant>? = null

    @Volatile
    private var baseUpdatedAt: String? = null

    fun currentLayoutToken(): String? = baseUpdatedAt

    suspend fun fetch(): InsightsLayout {
        cached?.let { (layout, at) -> if (clock().timeIntervalSince(at) < cacheTTL) return layout }
        try {
            val fetched = api.send(APIRequest.get<InsightsLayout>(path))
            baseUpdatedAt = fetched.updatedAt
            return keep(fetched)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val stale = cached?.first ?: throw error
            HLLog.api.warning("InsightsLayoutRepository.fetch failed, returning stale cache")
            return stale
        }
    }

    suspend fun update(layout: InsightsLayout, idempotencyKey: IdempotencyKey = IdempotencyKey()): InsightsLayout {
        val op = OutboxQueue.Operation(
            kind = OutboxKind.updateInsightsLayout,
            payload = encodeJSON(OverviewPayloads.UpdateInsightsLayout(layout.filteringForServer())).toByteString(),
            idempotencyKey = idempotencyKey.raw,
        )
        return outbox.writeAhead(op) { put(layout, idempotencyKey) }
    }

    /** Never waits in the queue: it is a wish of the moment. The answer has no token, so the next write goes without one. */
    suspend fun reset(): InsightsLayout {
        val echoed = keep(api.send(APIRequest.delete<InsightsLayout>(path)))
        baseUpdatedAt = null
        return echoed
    }

    suspend fun replayUpdate(layout: InsightsLayout, idempotencyKey: String): InsightsLayout = put(layout, IdempotencyKey(raw = idempotencyKey))

    fun invalidateCache() {
        cached = null
    }

    private fun keep(answer: InsightsLayout): InsightsLayout = answer.reconciled().also { cached = it to clock() }

    private suspend fun put(layout: InsightsLayout, idempotencyKey: IdempotencyKey): InsightsLayout = withOptimisticConflictRetry(
        conflictCode = OptimisticConflictCode.insightsLayout,
        token = baseUpdatedAt,
        write = { token ->
            val body = OptimisticWriteBody(layout.filteringForServer(), baseUpdatedAt = token)
            val raw = api.send(APIRequest.put<InsightsLayout, JsonObject>(path, body = body, idempotencyKey = idempotencyKey))
            baseUpdatedAt = raw.updatedAt
            keep(raw)
        },
        reread = {
            invalidateCache()
            fetch()
            baseUpdatedAt
        },
    )

    private companion object {
        const val path = "/api/insights/layout"
    }
}
