package dev.healthlog.android.services

import dev.healthlog.android.models.APIRefusal
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.sha256Hex
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * A policy may demand a second factor. Past the deadline the server refuses
 * everything but a few routes, so the client holds the rest back until it is set up.
 */
class MfaEnrollmentHoldState {
    /** A hash of the credential the hold is about. Null: no hold. */
    internal var credential: String? = null
    internal var onEngaged: (suspend () -> Unit)? = null

    /** The list of the server. Null: the built-in one counts. */
    internal var openPaths: List<MfaOpenPath>? = null
}

/** A route that a held session may still call. */
@Serializable(with = MfaOpenPath.Serializer::class)
data class MfaOpenPath(
    val path: String,
    val isPrefix: Boolean = false,
    /** Null is every method. */
    val methods: Set<String>? = null,
) {
    internal fun matches(path: String, method: String): Boolean {
        val pathMatches = if (isPrefix) path.startsWith(this.path) else path == this.path
        return pathMatches && (methods == null || method.uppercase() in methods)
    }

    internal object Serializer : HandWrittenCodable<MfaOpenPath>("MfaOpenPath") {
        override fun init(c: KeyedDecodingContainer): MfaOpenPath {
            val path = c.decode<String>("path")
            // Only an API route can widen what passes.
            if (!path.startsWith("/api/")) throw SerializationException("Not an API path")
            return MfaOpenPath(
                path = path,
                isPrefix = tryOrNull { c.decodeIfPresent<String>("match") } == "prefix",
                methods = tryOrNull { c.decodeIfPresent<List<String>>("methods") }?.map { it.uppercase() }?.toSet(),
            )
        }
    }
}

internal val APIClient.Companion.mfaEnrollmentRequiredCode: String
    get() = APIRefusal.mfaEnrollmentRequiredCode

internal fun APIClient.isMfaEnrollmentHeldNow(): Boolean {
    val held = mfaEnrollmentHold.credential ?: return false
    return held == currentHoldCredential()
}

/** Whether the hold counts for the session stored right now. */
suspend fun APIClient.isMfaEnrollmentHeld(): Boolean = withContext(isolation) { isMfaEnrollmentHeldNow() }

/** Told each time the hold begins. One that began earlier is told at once. */
suspend fun APIClient.setMfaEnrollmentHandler(handler: suspend () -> Unit) = withContext(isolation) {
    mfaEnrollmentHold.onEngaged = handler
    if (isMfaEnrollmentHeldNow()) Task { handler() }
}

suspend fun APIClient.engageMfaEnrollmentHold() = withContext(isolation) { engageHold() }

private fun APIClient.engageHold() {
    val credential = currentHoldCredential() ?: return
    val wasHeld = isMfaEnrollmentHeldNow()
    mfaEnrollmentHold.credential = credential
    if (wasHeld) return
    HLLog.api.notice("Second factor required by the server: requests held until it is set up")
    mfaEnrollmentHold.onEngaged?.let { handler -> Task { handler() } }
}

/** Lets requests out for one new look. The next refusal of the kind holds them again. */
suspend fun APIClient.releaseMfaEnrollmentHold() = withContext(isolation) {
    if (mfaEnrollmentHold.credential == null) return@withContext
    mfaEnrollmentHold.credential = null
    invalidateAuthMeSnapshot()
}

suspend fun APIClient.setMfaEnrollmentOpenPaths(openPaths: List<MfaOpenPath>?) = withContext(isolation) {
    mfaEnrollmentHold.openPaths = openPaths
}

internal fun APIClient.refuseWhileMfaEnrollmentHeld(path: String, method: HTTPMethod = HTTPMethod.get, body: ByteArray? = null) {
    if (!isMfaEnrollmentHeldNow()) return
    if (APIClient.passesMfaEnrollmentHold(path, method, body, mfaEnrollmentHold.openPaths)) return
    throw HLError.MfaEnrollmentRequired
}

/** A refused sign-in has no session to hold. Every other route does. */
internal fun APIClient.noteMfaEnrollmentRefusal(status: Int, errorCode: String?, url: URL?) {
    if (status != 403 || errorCode != APIClient.mfaEnrollmentRequiredCode) return
    if (APIClient.isSignInDoor(APIClient.apiPath(url?.path.orEmpty()))) return
    engageHold()
}

internal fun APIClient.Companion.passesMfaEnrollmentHold(
    path: String,
    method: HTTPMethod = HTTPMethod.get,
    body: ByteArray? = null,
    openPaths: List<MfaOpenPath>? = null,
): Boolean {
    val bare = apiPath(path)
    return when {
        isAlwaysOpen(bare, method, body) -> true
        openPaths != null -> openPaths.any { it.matches(bare, method.rawValue) }
        bare in confinedOpenPaths -> true
        bare.startsWith("/api/auth/me/mfa/") -> true
        bare.startsWith("/api/devices/") && method == HTTPMethod.delete -> true
        else -> bare == "/api/version" || bare.startsWith("/api/health")
    }
}

/** Never held: the ways in and out, and the account itself. */
internal fun APIClient.Companion.isAlwaysOpen(path: String, method: HTTPMethod, body: ByteArray?): Boolean = when {
    isSignInDoor(path) -> true
    path == "/api/auth/me" || path == "/api/auth/logout" -> true
    path.startsWith("/api/devices/") && path.length > "/api/devices/".length && method == HTTPMethod.delete -> true
    else -> path == "/api/auth/refresh" && method == HTTPMethod.post && isRevoke(body)
}

@Serializable
private data class Revoke(val revoke: Boolean? = null)

/** `{ refreshToken, revoke: true }`: signing out over the refresh route. */
internal fun APIClient.Companion.isRevoke(body: ByteArray?): Boolean =
    body != null && tryOrNull { decodeJSON<Revoke>(body) }?.revoke == true

internal val APIClient.Companion.confinedOpenPaths: Set<String>
    get() = setOf(
        "/api/auth/me",
        "/api/auth/logout",
        "/api/auth/reproof",
        "/api/auth/oidc/reproof",
        "/api/auth/passkeys",
        "/api/auth/passkey/register-options",
        "/api/auth/passkey/register-verify",
        "/api/auth/me/mfa",
    )

internal fun APIClient.Companion.isSignInDoor(path: String): Boolean {
    val bare = apiPath(path)
    return listOf("/api/auth/login", "/api/auth/register", "/api/auth/passkey/", "/api/auth/mfa", "/api/auth/oidc").any { bare.startsWith(it) }
}

/** The part from `/api/` on, for a server below a path. */
internal fun APIClient.Companion.apiPath(of: String): String {
    val bare = of.substringBefore('?')
    val start = bare.indexOf("/api/")
    return if (start < 0) bare else bare.substring(start)
}

private fun APIClient.currentHoldCredential(): String? =
    listOf(KeychainKey.refreshToken, KeychainKey.authToken).firstNotNullOfOrNull { keychain.getString(it)?.ifEmpty { null } }?.let(::sha256Hex)

// omitted: lossy, LossyEntry, value: `/api/auth/me` reads the list with `decodeLossyArray`
