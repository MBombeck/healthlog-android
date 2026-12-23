package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import java.time.Instant
import kotlinx.serialization.Serializable

/** What `GET /api/auth/me` says about the medical notice. No key and null both mean: never confirmed. */
@Serializable(with = AuthMeDisclaimer.Serializer::class)
data class AuthMeDisclaimer(val disclaimerAcknowledgedAt: Instant?) {
    internal object Serializer : HandWrittenCodable<AuthMeDisclaimer>("AuthMeDisclaimer") {
        override fun init(c: KeyedDecodingContainer) = AuthMeDisclaimer(c.decodeDateIfPresent("disclaimerAcknowledgedAt"))
    }
}

/** The version of the text the app showed. The server stores its own. */
@Serializable
data class DisclaimerAckBody(val version: String)

@Serializable
data class DisclaimerAckResponse(val acknowledgedVersion: String)

/** The one confirmation of the medical notice. It lives on the server and is never stored here. */
class DisclaimerAckRepository(private val api: APIClientProtocol) {
    suspend fun fetchAcknowledgedAt(): Instant? = api.send(APIRequest.get<AuthMeDisclaimer>("/api/auth/me")).disclaimerAcknowledgedAt

    suspend fun acknowledge(version: String): DisclaimerAckResponse =
        api.send(APIRequest.post<DisclaimerAckResponse, DisclaimerAckBody>("/api/onboarding/disclaimer", DisclaimerAckBody(version)))
}
