package dev.healthlog.android.services

import dev.healthlog.android.util.URL
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.portNumber
import dev.healthlog.android.util.sha256Hex
import dev.healthlog.android.util.tryOrNull

/** Which server a stored session belongs to. The tokens are good for the one that issued them and go to no other. */
object CredentialHostBinding {
    /** Their body holds the refresh token, so taking off the header is not enough. */
    internal val credentialBodyPaths: Set<String> = setOf("/api/auth/refresh", "/api/auth/logout")

    /** Without the user id: the sign-out reads it to clean up after the account. */
    internal val credentialKeys: List<String> = listOf(
        KeychainKey.authToken,
        KeychainKey.refreshToken,
        KeychainKey.refreshTokenExpiresAt,
        KeychainKey.refreshTokenExpiryStalled,
        KeychainKey.accessTokenExpiresAt,
        KeychainKey.credentialHostFingerprint,
    )

    /** `scheme://host[:port]` in lower case. */
    internal fun origin(of: URL?): String? {
        val host = of?.hostName?.lowercase() ?: return null
        val scheme = of.scheme?.lowercase() ?: "https"
        val port = of.portNumber
        return if (port == null) "$scheme://$host" else "$scheme://$host:$port"
    }

    internal fun fingerprint(of: URL?): String? = origin(of)?.let(::sha256Hex)

    /** Nothing stored, nothing to protect. A complete session without a binding takes on [url]. */
    internal fun admits(url: URL, keychain: KeychainStoring): Boolean {
        val hasCredential = keychain.getString(KeychainKey.authToken) != null || keychain.getString(KeychainKey.refreshToken) != null
        if (!hasCredential) return true
        val current = fingerprint(of = url) ?: return false
        val stored = keychain.getString(KeychainKey.credentialHostFingerprint)
        if (stored == null) {
            if (keychain.getString(KeychainKey.userID) == null) return true
            if (tryOrNull { keychain.setString(current, KeychainKey.credentialHostFingerprint) } == null) {
                // The next request tries again.
                HLLog.security.error("Credential host binding could not be stored.")
            }
            return true
        }
        return stored == current
    }

    internal fun discardCredentials(keychain: KeychainStoring) {
        for (key in credentialKeys) tryOrNull { keychain.remove(key) }
    }
}
