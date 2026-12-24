package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import java.util.concurrent.ConcurrentHashMap

/** The oxygen or the variability of one day, kept like the pulse. */
class IntradayVitalRepository(private val api: APIClientProtocol) {
    private val memo = ConcurrentHashMap<String, IntradayVitalDTO>()

    suspend fun fetch(kind: IntradayVitalDTO.Kind, dateKey: String?, todayKey: String): IntradayVitalDTO? {
        val memoKey = dateKey?.takeIf { it != todayKey }?.let { "${kind.rawValue}|$it" }
        if (memoKey != null) memo[memoKey]?.let { return it }
        val query = listOfNotNull("kind" to kind.rawValue, dateKey?.let { "date" to it })
        val payload = absentOn(403, 404, 422) { api.send(APIRequest.get<IntradayVitalDTO>("/api/insights/intraday", query = query)) }
        if (payload != null && memoKey != null) memo[memoKey] = payload
        return payload
    }

    fun invalidateCache() = memo.clear()
}
