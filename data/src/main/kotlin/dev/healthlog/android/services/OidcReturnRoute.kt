package dev.healthlog.android.services

import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.portNumber
import dev.healthlog.android.util.splitOmittingEmpty

/** How the sign-in at an identity provider comes back into the app. */
sealed interface OidcReturnRoute {
    /** `healthlog://oidc-callback?…`, which works with every server. */
    data class CustomScheme(val scheme: String) : OidcReturnRoute

    /** Only for a host this build is associated with and a server that announced the path. */
    data class Https(val host: String, val path: String) : OidcReturnRoute

    /** Null for the https return. */
    val customScheme: String?
        get() = (this as? CustomScheme)?.scheme

    companion object {
        val scheme: OidcReturnRoute = CustomScheme(OidcNativeFlow.callbackScheme)

        const val infoPlistKey = "HLAppLinkHosts"

        /** Asks the server for the https return. */
        internal val returnQueryItem: Pair<String, String> = "return" to "https"

        fun resolve(serverURL: URL?, appLinkHosts: List<String> = bundleHosts(), serverReturnPath: String?): OidcReturnRoute {
            val host = serverURL?.hostName?.lowercase() ?: return scheme
            if (serverURL.scheme?.lowercase() != "https" || (serverURL.portNumber != null && serverURL.portNumber != 443)) return scheme
            if (appLinkHosts.none { it.lowercase() == host }) return scheme
            if (serverReturnPath == null || !isSafePath(serverReturnPath)) return scheme
            return Https(host, serverReturnPath)
        }

        fun bundleHosts(bundle: Bundle = Bundle.main): List<String> = bundle.strings(infoPlistKey).orEmpty()

        /** A plain absolute path, with nothing in it that could lead elsewhere. */
        internal fun isSafePath(path: String): Boolean {
            if (!path.startsWith("/") || path.length > 128 || "//" in path) return false
            if (path.splitOmittingEmpty('/').any { it == "." || it == ".." }) return false
            return path.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "/-_." }
        }
    }
}

// omitted: sessionCallback: a type of Apple's session
