package dev.healthlog.android.repositories

import dev.healthlog.android.models.BYOCredentialsBody
import dev.healthlog.android.models.ConnectionDetails
import dev.healthlog.android.models.ConnectionPlace
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStatus
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.FitbitConsolidatedState
import dev.healthlog.android.models.IntegrationsRetirementPayload
import dev.healthlog.android.models.ManualSyncResult
import dev.healthlog.android.models.WhoopResumeResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable

/** `{}`, for a route that takes a body and wants nothing in it. */
@Serializable
internal class EmptyBody

/**
 * The requests of one connection, the same for every [ConnectionProvider];
 * what differs stands in that table. The sign-in is not here: it runs in the
 * browser, and the server never hands the keys of the service to the app.
 *
 * Nothing that reaches the service is sent twice: the server allows five to
 * ten of these a minute, and a retry would spend them on one tap.
 */
class ConnectionRepository(private val api: APIClientProtocol, val provider: ConnectionProvider) {
    private val base: String
        get() = provider.basePath

    // MARK: - Every connection

    suspend fun status(): ConnectionStatus = api.send(APIRequest.get<ConnectionStatus>("$base/status"))

    /** What was imported stays. */
    suspend fun disconnect() = api.sendVoid(APIRequest.post<EmptyPayload, _>("$base/disconnect", EmptyBody()))

    /** Answered with the verdict of the server. Dawarich answers that the fetch is queued instead. */
    suspend fun sync(): ManualSyncResult = api.send(APIRequest.post<ManualSyncResult, _>("$base/sync", EmptyBody(), maxRetries = 0))

    suspend fun test(): ConnectionTestResult {
        val path = provider.testPath ?: throw ConnectionUnsupported()
        return api.send(APIRequest.post<ConnectionTestResult, _>(path, EmptyBody(), maxRetries = 0))
    }

    /** Lets a paused connection fetch again. */
    suspend fun resume() {
        val path = provider.resumePath ?: return
        api.send(APIRequest.post<WhoopResumeResult, _>(path, EmptyBody()))
    }

    // MARK: - Address and key

    /** The server asks the service before it stores anything, so a wrong key fails here. Connecting again replaces what is stored. */
    suspend fun connect(details: ConnectionDetails) {
        val entered = details.trimmed
        val path = "$base/connect"
        api.sendVoid(
            when (provider) {
                ConnectionProvider.garmin ->
                    APIRequest.post<EmptyPayload, _>(path, KeyBody(entered.key, entered.region.rawValue, entered.validityDays), maxRetries = 0)
                ConnectionProvider.dawarich -> APIRequest.post<EmptyPayload, _>(path, AddressBody(entered.address, entered.key), maxRetries = 0)
                ConnectionProvider.nightscout -> APIRequest.post<EmptyPayload, _>(path, NightscoutBody(entered.address, entered.key), maxRetries = 0)
                ConnectionProvider.withings, ConnectionProvider.googleHealth, ConnectionProvider.oura, ConnectionProvider.polar,
                ConnectionProvider.strava, ConnectionProvider.fitbit,
                -> throw ConnectionUnsupported()
            },
        )
    }

    /** `garminConnectSchema` */
    @Serializable
    private class KeyBody(val apiKey: String, val region: String, val validityDays: Int? = null)

    /** `dawarichConnectSchema`, a closed shape: one more field is refused. */
    @Serializable
    private class AddressBody(val url: String, val apiKey: String)

    /** `nightscoutConnectSchema`. Its `allowPrivateHost` is left out: only the operator of the server can allow a private address. */
    @Serializable
    private class NightscoutBody(val url: String, val token: String)

    // MARK: - An app of the person's own at the service

    /** Stored encrypted; no read ever returns the secret. */
    suspend fun saveCredentials(clientId: String, clientSecret: String) =
        api.sendVoid(APIRequest.put<EmptyPayload, _>("$base/credentials", BYOCredentialsBody(clientId, clientSecret)))

    /** The connection made with them ends too. */
    suspend fun deleteCredentials() = api.sendVoid(APIRequest.delete<EmptyPayload>("$base/credentials"))

    // MARK: - Dawarich: the home place

    @Serializable
    private class PlacesPayload(val places: List<ConnectionPlace>)

    @Serializable
    private class HomeBody(val homePlaceId: Int)

    /** Read live from the instance of the person. */
    suspend fun places(): List<ConnectionPlace> =
        if (provider == ConnectionProvider.dawarich) api.send(APIRequest.get<PlacesPayload>("$base/places")).places else emptyList()

    @Serializable
    private class HomeAnswer(val homePlaceId: Int? = null)

    /** The home place the server stored. It measures the stored days again against it. */
    suspend fun saveHome(placeID: Int): Int? {
        if (provider != ConnectionProvider.dawarich) throw ConnectionUnsupported()
        return api.send(APIRequest.patch<HomeAnswer, _>("$base/settings", HomeBody(placeID), maxRetries = 0)).homePlaceId
    }

    // MARK: - Fitbit: the end

    /** From the one read that carries it. Null for every other source. */
    suspend fun fitbitState(): FitbitConsolidatedState? {
        if (provider != ConnectionProvider.fitbit) return null
        return api.send(APIRequest.get<IntegrationsRetirementPayload>("/api/integrations/status")).fitbitState
    }

    suspend fun dismissFitbitRemovalNotice() {
        if (provider != ConnectionProvider.fitbit) return
        api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/integrations/fitbit-removal-notice/dismiss", EmptyBody()))
    }
}

/** The app asked for something this source has no route for: a mistake in the app, not a state to explain. */
class ConnectionUnsupported : Exception()
