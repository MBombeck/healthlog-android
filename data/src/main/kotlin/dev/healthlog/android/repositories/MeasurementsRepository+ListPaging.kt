package dev.healthlog.android.repositories

import dev.healthlog.android.models.MeasurementListWireResponse
import dev.healthlog.android.models.MeasurementWireDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

internal val MeasurementsRepository.Companion.maxFollowUpPages: Int
    get() = 10

/** The server may give a shorter page than was asked for. Then the next ones are read as well. */
internal suspend fun MeasurementsRepository.Companion.fetchListRows(
    api: APIClientProtocol,
    query: List<Pair<String, String>>,
    limit: Int,
): List<MeasurementWireDTO> {
    val first = api.send(APIRequest.get<MeasurementListWireResponse>("/api/measurements", query = query))
    val rows = first.measurements.toMutableList()
    val applied = first.meta?.limit?.takeIf { it in 1 until limit } ?: return rows
    val total = first.meta?.total ?: limit
    var offset = applied
    var pages = 0
    while (offset < minOf(limit, total) && pages < maxFollowUpPages) {
        pages += 1
        val pageQuery = query.filter { it.first != "limit" && it.first != "offset" } + listOf("limit" to "${limit - offset}", "offset" to "$offset")
        val page = api.send(APIRequest.get<MeasurementListWireResponse>("/api/measurements", query = pageQuery))
        if (page.measurements.isEmpty()) break
        rows += page.measurements
        // The size of the page, not of what could be read: a skipped row took a place as well.
        offset += maxOf(1, page.meta?.limit ?: page.measurements.size)
    }
    return rows
}
