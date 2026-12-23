package dev.healthlog.android.repositories

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * What `GET /api/auth/me` says about the setup. The marker of the tour is not
 * written by the setup in the browser, so its own record and the profile itself
 * count too. Evidence is only ever found, never made up from a hole.
 */
@Serializable(with = AuthMeOnboarding.Serializer::class)
data class AuthMeOnboarding(
    /** Null on a server that does not know it. */
    val onboardingTourCompleted: Boolean?,
    /** `onboardingCompletedAt`: the setup in the browser was finished. */
    val hasSetupCompletionRecord: Boolean = false,
    /** A date of birth, a height or a gender. */
    val hasProfileSubstance: Boolean = false,
) {
    internal object Serializer : HandWrittenCodable<AuthMeOnboarding>("AuthMeOnboarding") {
        override fun init(c: KeyedDecodingContainer) = AuthMeOnboarding(
            onboardingTourCompleted = c.decodeIfPresent<Boolean>("onboardingTourCompleted"),
            hasSetupCompletionRecord = presentAndNotNull(c, "onboardingCompletedAt"),
            hasProfileSubstance = presentAndNotNull(c, "dateOfBirth") ||
                presentAndNotNull(c, "heightCm") ||
                tryOrNull { c.decode<String>("gender") }?.isEmpty() == false,
        )

        /** The value is not read: another type on the wire must not cost the answer. */
        private fun presentAndNotNull(c: KeyedDecodingContainer, key: String): Boolean = c.contains(key) && !c.decodeNil(key)
    }
}

/** Where the tour of the areas stands. The ids belong to the web app. */
@Serializable(with = TourProgress.Serializer::class)
data class TourProgress(
    val lastStopId: String?,
    val completedStopIds: List<String> = emptyList(),
    val status: Status,
    val updatedAt: Instant,
) {
    @Serializable(with = Status.Serializer::class)
    enum class Status(override val rawValue: String) : RawRepresentable {
        inProgress("in_progress"),
        completed("completed"),
        skipped("skipped"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Status>(Status.entries, unknownFallback = unknown)
    }

    internal object Serializer : HandWrittenCodable<TourProgress>("TourProgress") {
        override fun init(c: KeyedDecodingContainer) = TourProgress(
            lastStopId = c.decodeIfPresent<String>("lastStopId"),
            completedStopIds = c.decodeIfPresent<List<String>>("completedStopIds") ?: emptyList(),
            status = c.decode<Status>("status"),
            updatedAt = c.decodeDate("updatedAt"),
        )

        override fun encode(value: TourProgress, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.lastStopId, "lastStopId")
            c.encode(value.completedStopIds, "completedStopIds")
            c.encode(value.status, "status")
            c.encodeDate(value.updatedAt, "updatedAt")
        }
    }
}

@Serializable
data class TourUpdateBody(val completed: Boolean? = null, val outcome: String? = null, val progress: TourProgress? = null) {
    constructor(completed: Boolean, outcome: Outcome) : this(completed, outcome.rawValue)

    enum class Outcome(override val rawValue: String) : RawRepresentable {
        completed("completed"),
        skipped("skipped"),
    }
}

@Serializable
data class TourUpdateResponse(val onboardingTourCompleted: Boolean, val progress: TourProgress? = null)

// omitted: wireVocabulary: a parameter of TolerantServerEnum

/** Whether the setup of the account is done. The server keeps it, so it holds on every device. */
class OnboardingTourRepository(private val api: APIClientProtocol) {
    /** Throws when nobody answered, which is not a "no". */
    suspend fun fetchSetupState(): AuthMeOnboarding = api.send(APIRequest.get<AuthMeOnboarding>("/api/auth/me"))

    suspend fun markCompleted(outcome: TourUpdateBody.Outcome = TourUpdateBody.Outcome.completed): TourUpdateResponse =
        api.send(APIRequest.post<TourUpdateResponse, TourUpdateBody>("/api/onboarding/tour", TourUpdateBody(completed = true, outcome = outcome)))

    suspend fun reset(): TourUpdateResponse =
        api.send(APIRequest.post<TourUpdateResponse, TourUpdateBody>("/api/onboarding/tour", TourUpdateBody(completed = false)))
}
