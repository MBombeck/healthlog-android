package dev.healthlog.android.repositories

import dev.healthlog.android.models.AnalyticsSleepStagesEnvelope
import dev.healthlog.android.models.SleepRhythmDTO
import dev.healthlog.android.models.SleepStageBreakdownDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** What stands under the nights: the rhythm, and the stages over many of them. */
class SleepInsightsRepository(private val api: APIClientProtocol) {
    @Volatile
    private var cachedRhythm: SleepRhythmDTO? = null

    @Volatile
    private var cachedBreakdown: SleepStageBreakdownDTO? = null

    /** The server said once that there is none. It is not asked again. */
    @Volatile
    private var rhythmUnavailable = false

    @Volatile
    private var breakdownUnavailable = false

    fun invalidateCache() {
        cachedRhythm = null
        cachedBreakdown = null
        rhythmUnavailable = false
        breakdownUnavailable = false
    }

    fun cachedRhythmPayload(): SleepRhythmDTO? = cachedRhythm

    suspend fun rhythm(): SleepRhythmDTO? {
        if (rhythmUnavailable) return null
        val payload = absentOn(403, 404) { api.send(APIRequest.get<SleepRhythmDTO>("/api/sleep/rhythm")) }
        if (payload == null) rhythmUnavailable = true else cachedRhythm = payload
        return payload
    }

    fun cachedStageBreakdown(): SleepStageBreakdownDTO? = cachedBreakdown

    /** Null as well for an account whose nights have no stages. */
    suspend fun stageBreakdown(): SleepStageBreakdownDTO? {
        if (breakdownUnavailable) return null
        val envelope = absentOn(403, 404) { api.send(APIRequest.get<AnalyticsSleepStagesEnvelope>("/api/analytics")) }
        if (envelope == null) breakdownUnavailable = true else cachedBreakdown = envelope.sleepStages
        return envelope?.sleepStages
    }
}
