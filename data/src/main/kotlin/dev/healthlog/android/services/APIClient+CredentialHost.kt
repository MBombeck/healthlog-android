package dev.healthlog.android.services

import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.nilIfEmpty
import dev.healthlog.android.util.url

/**
 * Whether the stored credentials may go to [to]. If not they are discarded and
 * the session ends, unless this client is a leftover of an earlier address:
 * then they belong to the new one and stay.
 */
internal fun APIClient.admitsStoredCredentials(to: URL, path: String): Boolean {
    if (CredentialHostBinding.admits(to, keychain)) return true
    if (isStaleForStoredServer) {
        HLLog.security.error("Stored credentials refused for a client of a previous server address; kept.")
        if (path in CredentialHostBinding.credentialBodyPaths) throw HLError.Unauthorized
        return false
    }
    val hadSession = keychain.getString(KeychainKey.userID) != null
    CredentialHostBinding.discardCredentials(keychain)
    HLLog.security.error("Stored credentials refused for this origin and discarded.")
    val onUnauthorized = onUnauthorized
    if (hadSession && onUnauthorized != null) Task { onUnauthorized() }
    if (path in CredentialHostBinding.credentialBodyPaths) throw HLError.Unauthorized
    return false
}

/** The Keychain names another server than the one this client was built for. */
internal val APIClient.isStaleForStoredServer: Boolean
    get() {
        val stored = keychain.getString(KeychainKey.serverURL)?.nilIfEmpty ?: return false
        val storedOrigin = CredentialHostBinding.origin(of = url(stored)) ?: return false
        return storedOrigin != CredentialHostBinding.origin(of = environment.baseURL)
    }

/** Where the next request goes, read before it leaves: the tokens it brings belong to that origin. */
internal fun AuthService.credentialIssuer(): URL? =
    (api as? APIClient)?.environment?.baseURL ?: AppEnvironment.currentBaseURL(keychain)
