package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.DerivedBatchResponse
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.SameTimeBaselineMetric
import dev.healthlog.android.models.SameTimeBaselineType
import dev.healthlog.android.models.ScoreDayPoint
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.models.ScoreDetailEnvelope
import dev.healthlog.android.models.ScoreHistoryEnvelope
import dev.healthlog.android.models.dayPoints
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** `GET /api/insights/derived`: the scores and bands the server works out, one by one or all at once. */
class DerivedMetricsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null for a metric this server does not know. Its row is left out. */
    suspend fun fetch(metric: String, type: String? = null, day: String? = null, cached: Boolean = true): DerivedMetricDTO? {
        suspend fun networkFetch() =
            api.send(APIRequest.get<DerivedMetricDTO>("/api/insights/derived", query = query(metric = metric, type = type, day = day)))
        val cacheToken = (if (type == null) metric else "$metric:$type") + (if (day == null) "" else "@$day")
        val swr = swr.takeIf { cached }
        return absentOn(404, 422) {
            swr?.fetchCachingFirst(CacheKey.DerivedMetric(metric = cacheToken, day = cacheDay())) { networkFetch() } ?: networkFetch()
        }
    }

    /** Never from the store: the answer changes with every hour. */
    suspend fun fetchSameTimeBaseline(type: SameTimeBaselineType = SameTimeBaselineType.default): DerivedMetricDTO? =
        fetch(metric = SameTimeBaselineMetric.id, type = type.rawValue, cached = false)

    suspend fun fetchBatch(metrics: List<String>, forceRevalidate: Boolean = false): List<DerivedMetricDTO> =
        fetchBatchIfAnswered(metrics, forceRevalidate).orEmpty()

    /**
     * Null when nobody answered and nothing of today is stored, which is not the same as an empty answer. A server
     * that refuses or is broken answers with nothing: the scores have no line that would say how old they are.
     */
    suspend fun fetchBatchIfAnswered(metrics: List<String>, forceRevalidate: Boolean = false): List<DerivedMetricDTO>? {
        val tokens = batchTokens(metrics)
        if (tokens.isEmpty()) return emptyList()
        suspend fun networkFetch() =
            api.send(APIRequest.get<DerivedBatchResponse>("/api/insights/derived/batch", query = listOf("metrics" to tokens.joinToString(","))))
        return try {
            val response = swr?.fetchCachingFirst(batchKey(tokens, day = cacheDay()), forceRevalidate) { networkFetch() } ?: networkFetch()
            response.metrics.values.toList()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // One unknown name refuses the whole batch: then one by one.
            when {
                error is HLError.Server && (error.status == 404 || error.status == 422) -> fetchAll(metrics)
                error is HLError && error.isUnanswered -> cachedBatch(metrics)
                else -> emptyList()
            }
        }
    }

    /** After new readings: the next look asks the server. Only what is stored is thrown away. */
    suspend fun invalidateToday(metrics: List<String>, day: String = cacheDay()) {
        val swr = swr ?: return
        val tokens = batchTokens(metrics)
        val keys = buildList {
            if (tokens.isNotEmpty()) batchKey(tokens, day).let { if (swr.peek<DerivedBatchResponse>(it) != null) add(it) }
            for (metric in tokens) CacheKey.DerivedMetric(metric, day).let { if (swr.peek<DerivedMetricDTO>(it) != null) add(it) }
        }
        if (keys.isNotEmpty()) swr.invalidate(keys)
    }

    /** What is stored of today, without asking. */
    suspend fun cachedBatch(metrics: List<String>, day: String = cacheDay()): List<DerivedMetricDTO>? {
        val tokens = batchTokens(metrics)
        if (tokens.isEmpty()) return null
        return swr?.peek<DerivedBatchResponse>(batchKey(tokens, day))?.value?.metrics?.values?.toList()
    }

    suspend fun fetchAll(metrics: List<String>): List<DerivedMetricDTO> = coroutineScope {
        metrics.map { metric -> async { tryOrNull { fetch(metric) } } }.awaitAll().filterNotNull()
    }

    /** The page of a score on one day. Never from the store. */
    suspend fun fetchDetail(metric: String, day: String?): ScoreDetail? = absentOn(404, 422) {
        api.send(APIRequest.get<ScoreDetailEnvelope>("/api/insights/derived", query = query(metric = metric, type = null, day = day)))
    }?.detail

    /** Oldest first. Null for a server without the route. */
    suspend fun scoreHistory(score: String, days: Int): List<ScoreDayPoint>? = absentOn(404, 422) {
        api.send(APIRequest.get<ScoreHistoryEnvelope>("/api/insights/score-history", query = listOf("score" to score, "days" to "$days")))
    }?.dayPoints

    companion object {
        /** Each once, 24 at most, as the server takes them. */
        fun batchTokens(metrics: List<String>): List<String> = metrics.distinct().take(24)

        fun batchKey(tokens: List<String>, day: String): CacheKey = CacheKey.DerivedBatch(token = tokens.sorted().joinToString(","), day = day)

        internal fun query(metric: String, type: String?, day: String?): List<Pair<String, String>> =
            listOfNotNull("metric" to metric, type?.let { "type" to it }, day?.let { "day" to it })
    }
}
