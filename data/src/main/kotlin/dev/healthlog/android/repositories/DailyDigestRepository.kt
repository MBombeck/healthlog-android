package dev.healthlog.android.repositories

import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import kotlinx.serialization.Serializable

/** `/api/daily`: what the start page says today, and the answers to it. */
class DailyDigestRepository(private val api: APIClientProtocol, private val featureKeys: () -> String? = { ServerFeatureKeys.storedValue() }) {
    /** Null when the module is off or the server has no such page: then there is no card, and no error. */
    suspend fun fetch(): DailyDigest? = hidden {
        api.send(APIRequest<DailyDigest>(method = HTTPMethod.get, path = "/api/daily/digest", extraHeaders = digestHeaders(featureKeys())))
    }

    /** Only asked when the server lists it. */
    suspend fun fetchMorning(): DailyMorning? = hidden { api.send(APIRequest.get<DailyMorning>(morningPath)) }

    private suspend fun <T : Any> hidden(fetch: suspend () -> T): T? = try {
        absentOn(403, 404, 422) { fetch() }
    } catch (_: HLError.ModuleDisabled) {
        null
    }

    /** Waves an observation away. A second time does no harm. */
    suspend fun dismiss(itemKey: String) {
        api.send(APIRequest.post<EmptyResponse, DismissBody>("/api/daily/digest/dismiss", body = DismissBody(itemKey)))
    }

    /** The plan goes on, and the coach asks again in a week. */
    suspend fun coachCheckinKeep(planId: String) {
        val reviewDate = iso8601(HLClock.now().plusSeconds(coachCheckinReviewDays * 86_400))
        patchPlan(planId, PlanLifecycleBody(status = "active", reviewDate = reviewDate))
    }

    /** The plan ends without a word of blame. */
    suspend fun coachCheckinLetGo(planId: String) = patchPlan(planId, PlanLifecycleBody(status = "abandoned"))

    private suspend fun patchPlan(id: String, body: PlanLifecycleBody) {
        api.send(APIRequest.patch<EmptyResponse, PlanLifecycleBody>("/api/coach/plans/${percentEncode(id, allowed = urlPathAllowed)}", body = body))
    }

    @Serializable
    private data class DismissBody(val itemKey: String)

    @Serializable
    private data class PlanLifecycleBody(val status: String, val reviewDate: String? = null)

    companion object {
        const val morningPath = "/api/daily/morning"

        /** `COACH_CHECKIN_REVIEW_DAYS` of the server. */
        private const val coachCheckinReviewDays = 7L

        /** The server asks for a rating of the night only where the app names it. */
        fun digestHeaders(featureKeys: String?): Map<String, String> =
            if (ServerFeatureKeys.isOpen(ServerFeatureKey.sleepNightRating, stored = featureKeys)) {
                mapOf(HeroItemKind.declaredHeader to HeroItemKind.declaredHeaderValue(featureKeys))
            } else {
                emptyMap()
            }
    }
}
