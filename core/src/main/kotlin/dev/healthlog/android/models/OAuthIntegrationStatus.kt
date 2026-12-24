package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import java.time.Instant
import kotlinx.serialization.Serializable

/** The connection of Oura, Polar, Fitbit or Strava. */
@Serializable(with = OAuthIntegrationStatus.Serializer::class)
data class OAuthIntegrationStatus(
    val connected: Boolean,
    val configured: Boolean? = null,
    val lastSyncedAt: Instant? = null,
    val lastSuccessAt: Instant? = null,
    val lastAttemptAt: Instant? = null,
    val connectedAt: Instant? = null,
    val tokenExpiresAt: Instant? = null,
    val scope: String? = null,
    val health: ConnectionHealth? = null,
) {
    /** The services name the same moment differently. */
    val lastSync: Instant?
        get() = lastSyncedAt ?: lastSuccessAt

    internal object Serializer : HandWrittenCodable<OAuthIntegrationStatus>("OAuthIntegrationStatus") {
        override fun init(c: KeyedDecodingContainer) = OAuthIntegrationStatus(
            connected = c.decode<Boolean>("connected"),
            configured = c.decodeIfPresent<Boolean>("configured"),
            lastSyncedAt = c.decodeDateIfPresent("lastSyncedAt"),
            lastSuccessAt = c.decodeDateIfPresent("lastSuccessAt"),
            lastAttemptAt = c.decodeDateIfPresent("lastAttemptAt"),
            connectedAt = c.decodeDateIfPresent("connectedAt"),
            tokenExpiresAt = c.decodeDateIfPresent("tokenExpiresAt"),
            scope = c.decodeIfPresent<String>("scope"),
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }
}

/** Whether the account brought its own developer app. The keys themselves never come back. */
@Serializable(with = BYOCredentialsStatus.Serializer::class)
data class BYOCredentialsStatus(val hasCredentials: Boolean) {
    internal object Serializer : HandWrittenCodable<BYOCredentialsStatus>("BYOCredentialsStatus") {
        override fun init(c: KeyedDecodingContainer) = BYOCredentialsStatus(c.decodeIfPresent<Boolean>("hasCredentials") ?: false)
    }
}

@Serializable
data class BYOCredentialsBody(val clientId: String, val clientSecret: String)

@Serializable(with = ConnectionTestResult.Serializer::class)
data class ConnectionTestResult(val ok: Boolean, val latencyMs: Int? = null) {
    internal object Serializer : HandWrittenCodable<ConnectionTestResult>("ConnectionTestResult") {
        override fun init(c: KeyedDecodingContainer) = ConnectionTestResult(c.decodeIfPresent<Boolean>("ok") ?: false, c.decodeIfPresent<Int>("latencyMs"))
    }
}

@Serializable(with = NightscoutStatus.Serializer::class)
data class NightscoutStatus(
    val connected: Boolean,
    val configured: Boolean? = null,
    val hasToken: Boolean? = null,
    val allowPrivateHost: Boolean? = null,
    val lastSuccessAt: Instant? = null,
    val lastAttemptAt: Instant? = null,
    val health: ConnectionHealth? = null,
) {
    internal object Serializer : HandWrittenCodable<NightscoutStatus>("NightscoutStatus") {
        override fun init(c: KeyedDecodingContainer) = NightscoutStatus(
            connected = c.decode<Boolean>("connected"),
            configured = c.decodeIfPresent<Boolean>("configured"),
            hasToken = c.decodeIfPresent<Boolean>("hasToken"),
            allowPrivateHost = c.decodeIfPresent<Boolean>("allowPrivateHost"),
            lastSuccessAt = c.decodeDateIfPresent("lastSuccessAt"),
            lastAttemptAt = c.decodeDateIfPresent("lastAttemptAt"),
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }
}
