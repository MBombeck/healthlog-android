package dev.healthlog.android.services

import dev.healthlog.android.util.URL
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.queryItems

/** How the sign-in at WHOOP ended. The server says it in the address it comes back with. */
sealed interface WhoopConnectOutcome {
    data object Connected : WhoopConnectOutcome
    data class Failed(val reason: String) : WhoopConnectOutcome
    data object Canceled : WhoopConnectOutcome

    val userFacingMessage: String?
        get() = when (this) {
            Connected, Canceled -> null
            is Failed -> when (reason) {
                "rate_limited" -> localized("WHOOP is rate-limiting requests. Try again in a moment.")
                "connect", "" -> localized("Couldn't start the WHOOP connection. Please try again.")
                "denied", "access_denied" -> localized("WHOOP access was declined. Connect again to grant access.")
                "invalid_state", "state" -> localized("The WHOOP sign-in expired. Please connect again.")
                "not_configured", "credentials" -> localized("Save your WHOOP credentials before connecting.")
                OAuthConnectReason.alreadyLinked, OAuthConnectReason.ownerConflict -> OAuthConnectReason.alreadyLinkedMessage(provider = "WHOOP")
                else -> localized("WHOOP connection failed. Please try again.")
            }
        }

    companion object {
        fun from(callbackURL: URL): WhoopConnectOutcome? = from(queryItems = callbackURL.queryItems)

        fun from(queryItems: List<Pair<String, String?>>): WhoopConnectOutcome? = when (queryItems.firstOrNull { it.first == "whoop" }?.second) {
            "connected" -> Connected
            "error" -> Failed(queryItems.firstOrNull { it.first == "reason" }?.second.orEmpty())
            else -> null
        }
    }
}

/** Another account of this server has the same service account. */
object OAuthConnectReason {
    const val alreadyLinked = "already_linked"
    const val ownerConflict = "owner_conflict"

    fun message(`for`: String, provider: String): String? = if (`for` == alreadyLinked || `for` == ownerConflict) alreadyLinkedMessage(provider) else null

    internal fun alreadyLinkedMessage(provider: String): String = localized("integration.oauth.alreadyLinked %@", provider)
}

/** Opens the page of the server that starts the sign-in at WHOOP. Swift declares it in `WhoopConnectService.swift`; `:platform` has the one with the browser. */
fun interface WhoopConnecting {
    suspend fun connect(connectURL: URL): WhoopConnectOutcome
}
