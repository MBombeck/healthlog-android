package dev.healthlog.android.util

import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import kotlinx.serialization.Serializable

/**
 * One extra HTTP header for the configured server. An instance behind a
 * zero-trust proxy lets a request through only with the proxy's credentials.
 */
@Serializable
data class ServerAccessHeader(val name: String, val value: String)

/**
 * The extra headers of this install, stored as JSON in the Keychain. Per
 * install and not per account: the proxy stands in front of the server, so
 * they are needed before anyone has signed in.
 */
object ServerAccessHeaders {
    const val maximumCount = 8
    internal const val maximumNameLength = 64
    internal const val maximumValueLength = 4096

    /** Names the app or the transport owns. A header of the user must not break sign-in, idempotency or framing. */
    internal val reservedNames: Set<String> = setOf(
        "accept", "accept-encoding", "authorization", "connection",
        "content-length", "content-type", "cookie", "host", "idempotency-key",
        "keep-alive", "origin", "proxy-authorization", "proxy-connection",
        "referer", "te", "trailer", "transfer-encoding", "upgrade", "user-agent",
        "x-client-type", "x-device-id",
    )

    enum class Preset(override val rawValue: String) : RawRepresentable {
        cloudflareAccess("cloudflareAccess"),
        pangolin("pangolin"),
        ;

        val headerNames: List<String>
            get() = when (this) {
                cloudflareAccess -> listOf("CF-Access-Client-Id", "CF-Access-Client-Secret")
                pangolin -> listOf("P-Access-Token-Id", "P-Access-Token")
            }
    }

    sealed class ValidationError : Exception() {
        data class EmptyName(val index: Int) : ValidationError()
        data class InvalidName(val index: Int) : ValidationError()
        data class ReservedName(val index: Int) : ValidationError()
        data class DuplicateName(val index: Int) : ValidationError()
        data class EmptyValue(val index: Int) : ValidationError()
        data class InvalidValue(val index: Int) : ValidationError()
        data object TooMany : ValidationError()
    }

    /** Trims every entry, drops rows left empty and checks the rest. Answers the list as it is stored and sent. */
    fun normalized(headers: List<ServerAccessHeader>): List<ServerAccessHeader> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<ServerAccessHeader>()
        for ((index, raw) in headers.withIndex()) {
            val name = raw.name.trimmingWhitespacesAndNewlines()
            val value = raw.value.trimmingWhitespacesAndNewlines()
            if (name.isEmpty() && value.isEmpty()) continue
            if (name.isEmpty()) throw ValidationError.EmptyName(index)
            if (!isValidName(name)) throw ValidationError.InvalidName(index)
            val lower = name.lowercase()
            if (isReserved(lower)) throw ValidationError.ReservedName(index)
            if (!seen.add(lower)) throw ValidationError.DuplicateName(index)
            if (value.isEmpty()) throw ValidationError.EmptyValue(index)
            if (!isValidValue(value)) throw ValidationError.InvalidValue(index)
            result += ServerAccessHeader(name, value)
        }
        if (result.size > maximumCount) throw ValidationError.TooMany
        return result
    }

    /** RFC 9110 `token`: visible ASCII without separators. */
    internal fun isValidName(name: String): Boolean =
        name.length in 1..maximumNameLength && name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "!#$%&'*+-.^_`|~" }

    /** Visible ASCII and inner spaces. No line break, so a pasted value cannot add a second header. */
    internal fun isValidValue(value: String): Boolean =
        value.encodeToByteArray().size in 1..maximumValueLength && value.all { it.code in 0x20..0x7E }

    internal fun isReserved(lowercasedName: String): Boolean =
        lowercasedName in reservedNames || lowercasedName.startsWith("sec-") || lowercasedName.startsWith("proxy-")

    /**
     * A missing or no longer valid entry reads as "no headers": a request
     * without them fails at the proxy with a clear status. A stored name that
     * has become reserved is dropped, the others stay.
     */
    fun load(keychain: KeychainStoring): List<ServerAccessHeader> {
        val json = keychain.getString(KeychainKey.serverAccessHeaders) ?: return emptyList()
        val decoded = tryOrNull { hlJson.decodeFromString<List<ServerAccessHeader>>(json) } ?: return emptyList()
        return tryOrNull { normalized(decoded.filterNot { isReservedStoredName(it.name) }) } ?: emptyList()
    }

    private fun isReservedStoredName(name: String): Boolean = isReserved(name.trimmingWhitespacesAndNewlines().lowercase())

    /** Checks and stores [headers]; an empty list removes the entry. Answers the list as stored. */
    fun save(headers: List<ServerAccessHeader>, keychain: KeychainStoring): List<ServerAccessHeader> {
        val valid = normalized(headers)
        if (valid.isEmpty()) {
            keychain.remove(KeychainKey.serverAccessHeaders)
            return emptyList()
        }
        keychain.setString(hlJson.encodeToString(valid), KeychainKey.serverAccessHeaders)
        return valid
    }

    /** Replaces what stands under the same name. */
    fun apply(headers: List<ServerAccessHeader>, to: URLRequest) {
        for (header in headers) to.setValue(header.value, forHTTPHeaderField = header.name)
    }

    /** Fields that may follow a redirect to another host. Every credential stays with the configured server. */
    internal val crossHostRedirectAllowlist: Set<String> = setOf("accept", "accept-language", "content-type", "user-agent", "x-client-type")

    fun redirectRequest(original: URLRequest?, proposed: URLRequest): URLRequest {
        val from = original?.url ?: return proposed
        if (isSameHost(from, proposed.url)) return proposed
        val stripped = proposed.copy()
        for (name in proposed.allHTTPHeaderFields.keys) {
            if (name.lowercase() !in crossHostRedirectAllowlist) stripped.setValue(null, forHTTPHeaderField = name)
        }
        return stripped
    }

    /**
     * A credential in the body never leaves the host: a 307 or 308 sends
     * method and body again, and on these routes the body is a password or a
     * token. Null means the redirect is not followed.
     */
    fun followedRedirect(original: URLRequest?, proposed: URLRequest): URLRequest? {
        val from = original?.url
        if (from != null && !isSameHost(from, proposed.url) && carriesCredentialBody(path = from.path.orEmpty())) return null
        return redirectRequest(original, proposed)
    }

    /** Matched at the end of the path, so a server below a path prefix counts. */
    internal val credentialBodyPaths: List<String> = listOf(
        "/api/auth/login",
        "/api/auth/refresh",
        "/api/auth/logout",
        "/api/auth/password",
        "/api/auth/register",
        "/api/auth/mfa/verify",
        "/api/auth/mfa/webauthn/verify",
        "/api/auth/passkey/login-verify",
        "/api/auth/native/token",
        "/api/auth/oidc/native/token",
    )

    internal fun carriesCredentialBody(path: String): Boolean = credentialBodyPaths.any { path.endsWith(it) }

    /** Same host and same explicit port. The scheme is ignored: from http to https on one host keeps the headers. */
    fun isSameHost(lhs: URL, rhs: URL): Boolean {
        val lhsHost = lhs.hostName?.lowercase() ?: return false
        val rhsHost = rhs.hostName?.lowercase() ?: return false
        return lhsHost == rhsHost && lhs.portNumber == rhs.portNumber
    }
}
