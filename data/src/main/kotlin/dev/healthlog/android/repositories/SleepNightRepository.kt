package dev.healthlog.android.repositories

import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepNightEnvelope
import dev.healthlog.android.models.SleepRatingBody
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveOutcome
import dev.healthlog.android.models.of
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** One night after the other, by the day of waking. */
class SleepNightRepository(private val api: APIClientProtocol) {
    private val cache = ConcurrentHashMap<String, SleepNightDTO>()

    /** Without a date the newest night there is. */
    suspend fun night(`for`: Instant?): SleepNightDTO = night(forDayKey = `for`?.let { dayKey(`for` = it) })

    /** A night this server knows nothing of is an empty one, no error. */
    suspend fun night(forDayKey: String?): SleepNightDTO {
        val query = listOfNotNull(forDayKey?.let { "date" to it })
        val night = absentOn(404, 422) { api.send(APIRequest.get<SleepNightEnvelope>("/api/sleep/night", query = query)) }?.data
            ?: SleepNightDTO(main = null, naps = emptyList())
        store(night, forDayKey)
        return night
    }

    fun cachedNight(forDayKey: String?): SleepNightDTO? = cache[forDayKey ?: latestCacheKey]

    /** Sent once: nobody wants a rating to arrive an hour later. */
    suspend fun rate(dayKey: String, rating: SleepRatingLevel): SleepRatingSaveOutcome {
        val body = encodeJSON(SleepRatingBody(date = dayKey, rating = rating.rawValue))
        val (_, response) = api.download(APIRequest<ByteArray>(method = HTTPMethod.put, path = ratingPath, body = body, maxRetries = 0))
        for ((key, night) in cache.toMap()) {
            if (key == dayKey || (key == latestCacheKey && anchorKey(of = night) == dayKey)) cache[key] = night.with(rating = rating.rawValue)
        }
        return if (response.statusCode == 201) SleepRatingSaveOutcome.created else SleepRatingSaveOutcome.replaced
    }

    fun invalidateCache() = cache.clear()

    /** The newest night is also the one of its day, so going back and forth asks nobody. */
    private fun store(night: SleepNightDTO, forDayKey: String?) {
        cache[forDayKey ?: latestCacheKey] = night
        if (forDayKey == null) night.main?.let { cache[utcDayKey(`for` = it.night)] = night }
    }

    companion object {
        const val ratingPath = "/api/sleep/rating"
        private const val latestCacheKey = "__latest__"

        private fun anchorKey(of: SleepNightDTO): String? = (of.main ?: of.naps.firstOrNull())?.let { utcDayKey(`for` = it.night) }

        /** The day of waking in the zone of the account, as the server counts it. */
        fun dayKey(`for`: Instant, timeZone: ZoneId = ProfileDay.timeZone): String = ProfileDay.key(`for`, timeZone)

        /** For a moment that already is the key of a day. */
        fun utcDayKey(`for`: Instant): String = ProfileDay.key(ofAnchor = `for`)

        fun date(fromDayKey: String): Instant? = ProfileDay.anchor(forKey = fromDayKey)
    }
}
