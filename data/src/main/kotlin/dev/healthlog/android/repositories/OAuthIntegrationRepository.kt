package dev.healthlog.android.repositories

import dev.healthlog.android.models.BYOCredentialsBody
import dev.healthlog.android.models.BYOCredentialsStatus
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.FitbitConsolidatedState
import dev.healthlog.android.models.IntegrationsRetirementPayload
import dev.healthlog.android.models.ManualSyncResult
import dev.healthlog.android.models.OAuthIntegrationStatus
import dev.healthlog.android.models.WhoopResumeResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** `{}`, for a route that takes a body and wants nothing in it. */
@Serializable
internal class EmptyBody

/** Oura, Polar, Fitbit and Strava. They differ in their name and in what they can do. */
class OAuthIntegrationRepository(private val api: APIClientProtocol, private val provider: Provider) {
    enum class Provider(override val rawValue: String) : RawRepresentable {
        oura("oura"),
        polar("polar"),
        fitbit("fitbit"),
        strava("strava"),
        ;

        val supportsManualSync: Boolean
            get() = when (this) {
                oura, polar, fitbit, strava -> true
            }
        val supportsConnectionTest: Boolean
            get() = when (this) {
                oura, polar, strava -> true
                fitbit -> false
            }

        /** None of them can be set going again by hand yet. */
        val resumePath: String?
            get() = when (this) {
                fitbit, oura, polar, strava -> null
            }
    }

    private val base: String
        get() = "/api/${provider.rawValue}"

    suspend fun status(): OAuthIntegrationStatus = api.send(APIRequest.get<OAuthIntegrationStatus>("$base/status"))

    suspend fun fitbitState(): FitbitConsolidatedState? {
        if (provider != Provider.fitbit) return null
        return api.send(APIRequest.get<IntegrationsRetirementPayload>("/api/integrations/status")).fitbitState
    }

    suspend fun dismissFitbitRemovalNotice() {
        if (provider != Provider.fitbit) return
        api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/integrations/fitbit-removal-notice/dismiss", EmptyBody()))
    }

    suspend fun disconnect() = api.sendVoid(APIRequest.post<EmptyPayload, _>("$base/disconnect", EmptyBody()))

    /** Once: a second attempt would count against the limit of the service. */
    suspend fun sync(): ManualSyncResult = api.send(APIRequest.post<ManualSyncResult, _>("$base/sync", EmptyBody(), maxRetries = 0))

    suspend fun resume() {
        val path = provider.resumePath ?: return
        api.send(APIRequest.post<WhoopResumeResult, _>(path, EmptyBody()))
    }

    suspend fun credentialsStatus(): BYOCredentialsStatus = api.send(APIRequest.get<BYOCredentialsStatus>("$base/credentials"))

    suspend fun saveCredentials(clientId: String, clientSecret: String) =
        api.sendVoid(APIRequest.put<EmptyPayload, _>("$base/credentials", BYOCredentialsBody(clientId, clientSecret)))

    suspend fun deleteCredentials() = api.sendVoid(APIRequest.delete<EmptyPayload>("$base/credentials"))

    suspend fun test(): ConnectionTestResult = api.send(APIRequest.post<ConnectionTestResult, _>("$base/test", EmptyBody()))
}
