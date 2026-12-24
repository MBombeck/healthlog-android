package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import java.util.concurrent.ConcurrentHashMap

/** The pulse of one day. A day that is over is kept until the app ends, today is always asked for. */
class IntradayPulseRepository(private val api: APIClientProtocol) {
    private val memo = ConcurrentHashMap<String, IntradayPulseDTO>()

    /** The server said once that there is no such page. Then it is not asked at every opening. */
    @Volatile
    private var unavailable = false

    /** Without [dateKey] the server says which day today is. */
    suspend fun fetch(dateKey: String?, todayKey: String): IntradayPulseDTO? {
        if (unavailable) return null
        val pastDay = dateKey?.takeIf { it != todayKey }
        if (pastDay != null) memo[pastDay]?.let { return it }
        val query = listOfNotNull(dateKey?.let { "date" to it })
        val payload = absentOn(403, 404, 422) { api.send(APIRequest.get<IntradayPulseDTO>("/api/insights/pulse/intraday", query = query)) }
        if (payload == null) unavailable = true else if (pastDay != null) memo[pastDay] = payload
        return payload
    }

    fun invalidateCache() {
        memo.clear()
        unavailable = false
    }
}
