package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * `GET /api/<provider>/status`, one shape for every [ConnectionProvider]. The
 * routes agree on `connected` and `health`; everything else belongs to one or
 * a few. How the connection is doing is [health] only: a server before v1.42.4
 * sends none, and the page then shows no line rather than a guess.
 */
@Serializable(with = ConnectionStatus.Serializer::class)
data class ConnectionStatus(
    val connected: Boolean,
    /** Withings and Google Health: the app of the person is stored. The sources with a key: something is stored. */
    val configured: Boolean? = null,
    /** Oura, Polar and Strava: there is an app to sign in with, the person's own or that of the server. */
    val available: Boolean? = null,
    /** Oura, Polar and Strava: the person stored an app of their own. */
    val hasOwnCredentials: Boolean? = null,
    val lastSyncedAt: Instant? = null,
    val lastSuccessAt: Instant? = null,
    val health: ConnectionHealth? = null,
    /** Garmin: when the key stops working. */
    val keyExpiry: ConnectionKeyExpiry? = null,
    /** Dawarich: whether the home place is chosen. Which one it is does not come. */
    val homePlaceSet: Boolean? = null,
) {
    /** The time of the connection, else that of the ledger, else the one in `health`: Dawarich sends only that. */
    val lastSync: Instant?
        get() = lastSyncedAt ?: lastSuccessAt ?: health?.lastSuccessAt

    fun hasOwnApp(with: ConnectionProvider): Boolean {
        val setup = with.setup as? ConnectionProvider.Setup.SignIn ?: return false
        return (if (setup.sharedApp) hasOwnCredentials else configured) ?: false
    }

    /** Whether the server has an app to start the sign-in with. One that does not say counts as yes: the sign-in then explains itself. */
    fun canSignIn(with: ConnectionProvider): Boolean {
        val setup = with.setup as? ConnectionProvider.Setup.SignIn ?: return false
        return (if (setup.sharedApp) available else configured) ?: true
    }

    internal object Serializer : HandWrittenCodable<ConnectionStatus>("ConnectionStatus") {
        override fun init(c: KeyedDecodingContainer) = ConnectionStatus(
            connected = c.decode<Boolean>("connected"),
            configured = c.decodeIfPresent<Boolean>("configured"),
            available = c.decodeIfPresent<Boolean>("available"),
            hasOwnCredentials = c.decodeIfPresent<Boolean>("hasOwnCredentials"),
            lastSyncedAt = c.decodeDateIfPresent("lastSyncedAt"),
            lastSuccessAt = c.decodeDateIfPresent("lastSuccessAt"),
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
            keyExpiry = tryOrNull { c.decodeIfPresent<ConnectionKeyExpiry>("keyExpiry") },
            homePlaceSet = tryOrNull { c.decodeIfPresent<Boolean>("homePlaceSet") },
        )
    }
}

/** When a pasted key stops working, as the server resolved it. */
@Serializable(with = ConnectionKeyExpiry.Serializer::class)
data class ConnectionKeyExpiry(
    /** `ok`, `expiring` (a week ahead), `expired`, `unknown`, or a word of a newer server. */
    val state: String,
    val expiresAt: Instant?,
) {
    val needsNewKey: Boolean
        get() = state == "expiring" || state == "expired"

    internal object Serializer : HandWrittenCodable<ConnectionKeyExpiry>("ConnectionKeyExpiry") {
        override fun init(c: KeyedDecodingContainer) = ConnectionKeyExpiry(c.decode<String>("state"), c.decodeDateIfPresent("expiresAt"))
    }
}

/** What the page of a connection is about right now. One answer for every source. */
enum class ConnectionStage {
    /** Nothing read yet. */
    loading,

    /** The service turned its interface off: Fitbit. */
    retired,
    connected,

    /** A sign-in needs an app of the person's own at the service first. */
    needsOwnApp,
    signIn,

    /** The form with address and key. */
    details,
    ;

    companion object {
        fun of(provider: ConnectionProvider, status: ConnectionStatus?, isRetired: Boolean = false): ConnectionStage = when {
            isRetired -> retired
            status == null -> loading
            status.connected -> connected
            !provider.usesSignIn -> details
            status.canSignIn(with = provider) -> signIn
            else -> needsOwnApp
        }
    }
}

/** A place on the Dawarich of the person. */
@Serializable
data class ConnectionPlace(val id: Int, val name: String)

@Serializable
class BYOCredentialsBody(val clientId: String, val clientSecret: String)

@Serializable(with = ConnectionTestResult.Serializer::class)
data class ConnectionTestResult(val ok: Boolean, val latencyMs: Int? = null) {
    internal object Serializer : HandWrittenCodable<ConnectionTestResult>("ConnectionTestResult") {
        override fun init(c: KeyedDecodingContainer) = ConnectionTestResult(c.decodeIfPresent<Boolean>("ok") ?: false, c.decodeIfPresent<Int>("latencyMs"))
    }
}
