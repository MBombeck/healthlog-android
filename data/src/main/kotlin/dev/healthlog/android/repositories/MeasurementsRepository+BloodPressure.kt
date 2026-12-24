package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MeasurementRecentLimits
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementAggregator
import dev.healthlog.android.models.MeasurementListWireResponse
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.wire
import dev.healthlog.android.services.APIRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Both halves are asked for by themselves, or a row would read "124/0". */
internal suspend fun MeasurementsRepository.recentBloodPressurePairScoped(limit: Int, sourceEq: MeasurementSource? = null): List<Measurement> {
    val fetch: suspend () -> List<Measurement> = {
        suspend fun page(typeKey: String): MeasurementListWireResponse {
            val query = mutableListOf("limit" to "$limit", "type" to typeKey)
            if (sourceEq != null && sourceEq != MeasurementSource.unknown) query += "sourceEq" to sourceEq.wire.rawValue
            return api.send(APIRequest.get<MeasurementListWireResponse>("/api/measurements", query = query))
        }
        coroutineScope {
            val sys = async { page("BLOOD_PRESSURE_SYS") }
            val dia = async { page("BLOOD_PRESSURE_DIA") }
            MeasurementAggregator.mergeBloodPressure(sys.await().measurements + dia.await().measurements)
        }
    }
    var cacheType = MeasurementRecentLimits.bloodPressurePairType
    if (sourceEq != null) cacheType += ":src:${sourceEq.wire.rawValue}"
    val rows = try {
        listCache(limit)?.fetchCachingFirst(CacheKey.MeasurementsRecentKind(cacheType, limit), fetch = fetch) ?: fetch()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        // An older server that does not know the filter. The page of all kinds holds both halves.
        recent(limit)
    }
    return rows.filter { it.kind == MetricKind.bloodPressure && (sourceEq == null || it.source == sourceEq) }
}
