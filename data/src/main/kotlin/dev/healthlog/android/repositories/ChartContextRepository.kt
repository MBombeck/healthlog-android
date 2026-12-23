package dev.healthlog.android.repositories

import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** What a chart marks around its line: medication, illness, cycle. The whole record up to today. */
class ChartContextRepository(private val api: APIClientProtocol) {
    suspend fun fetch(): ChartContext = api.send(APIRequest.get<ChartContext>(path))

    companion object {
        const val path = "/api/insights/context"
    }
}
