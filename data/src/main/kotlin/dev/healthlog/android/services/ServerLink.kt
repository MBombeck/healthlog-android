package dev.healthlog.android.services

import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.splitOmittingEmpty

/**
 * A pasted or scanned link, reduced to what the setup needs: the address of the
 * server and, from an invite, its token.
 *
 * The web hands out `https://<server>/auth/register?invite=hlv_…` and
 * `https://<server>/invite/hlv_…`; people also copy whatever page of their
 * server they have open. The address is the origin in every case, and it still
 * goes through the check and the confirmation like a typed one.
 *
 * The token is a secret: it is held in memory, never logged, and only ever used
 * against the server it came with, see [inviteToken].
 */
data class ServerLink(
    /** Scheme, host and port, nothing else. */
    val address: String,
    /** Null for a plain address or a damaged token. */
    val inviteToken: String? = null,
) {
    /** The token, if [forConfirmed] is the server this link named. Who goes back and types another address does not carry the invite over to it. */
    fun inviteToken(forConfirmed: URL): String? = inviteToken.takeIf { origin(forConfirmed) == address }

    override fun toString(): String = "ServerLink($address)"

    companion object {
        /**
         * Stricter than the field for the address: https in every build, no other
         * scheme and no user name in front of the host, because nobody proofread
         * this text. Throws an [AppEnvironment.URLValidationError], so the page
         * shows the sentences it already has.
         */
        fun parsing(raw: String): ServerLink {
            val url = AppEnvironment.validate(candidate(raw))
            if (url.scheme?.lowercase() != "https") throw AppEnvironment.URLValidationError.InsecureScheme
            if (url.rawUserInfo != null) throw AppEnvironment.URLValidationError.Malformed
            val origin = origin(url) ?: throw AppEnvironment.URLValidationError.MissingHost
            return ServerLink(address = origin, inviteToken = invite(url))
        }

        /** The first https link of a shared message, else the whole text. The scheme goes to lower case, since a QR code may be written in capitals. */
        private fun candidate(raw: String): String {
            val words = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val first = words.firstOrNull() ?: throw AppEnvironment.URLValidationError.Empty
            // Several words without a link are prose, not an address.
            val candidate = words.firstOrNull { it.lowercase().startsWith("https://") } ?: first.takeIf { words.size == 1 }
                ?: throw AppEnvironment.URLValidationError.Malformed
            val separator = candidate.indexOf("://")
            if (separator < 0) return candidate
            val scheme = candidate.take(separator).lowercase()
            if (scheme != "https") throw AppEnvironment.URLValidationError.InsecureScheme
            return scheme + candidate.drop(separator)
        }

        /** Scheme and host in lower case, with the port when one is written. */
        private fun origin(of: URL): String? {
            val scheme = of.scheme?.lowercase() ?: return null
            val host = of.hostName?.lowercase()?.ifEmpty { null } ?: return null
            val port = if (of.port < 0 || scheme == "https" && of.port == 443) "" else ":${of.port}"
            return "$scheme://$host$port"
        }

        /** `/auth/register` with the token in the query, or `/invite` with it there or as the next part of the path. */
        private fun invite(url: URL): String? {
            val parts = url.path.orEmpty().splitOmittingEmpty('/')
            val query = url.query.orEmpty().split('&').mapNotNull { pair -> pair.split('=', limit = 2).takeIf { it.size == 2 } }.associate { it[0] to it[1] }
            val candidates = when {
                url.path == "/auth/register" -> listOf(query["invite"], query["token"])
                parts.firstOrNull() == "invite" -> listOf(query["invite"], query["token"], parts.getOrNull(1).takeIf { parts.size == 2 })
                else -> emptyList()
            }
            return candidates.firstOrNull { it != null && token.matches(it) }
        }

        /** As the server makes them. Anything else is a damaged link. */
        private val token = Regex("hlv_[A-Za-z0-9_-]{16,128}")
    }
}
