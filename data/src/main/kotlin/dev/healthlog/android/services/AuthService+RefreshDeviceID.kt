package dev.healthlog.android.services

import dev.healthlog.android.util.tryOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

internal const val refreshDeviceIDAttempts = 3
internal val refreshDeviceIDRetryDelay: Duration = 150.milliseconds

/**
 * The server refuses a refresh without the id of the device and ends the
 * session. So the id is asked for more than once, and without one nothing goes out.
 */
internal suspend fun AuthService.deviceIDForRefresh(): String? {
    for (attempt in 1..refreshDeviceIDAttempts) {
        tryOrNull { keychain.deviceID() }?.ifEmpty { null }?.let { return it }
        if (attempt < refreshDeviceIDAttempts) delay(refreshDeviceIDRetryDelay)
    }
    HLLog.auth.warning("Refresh deferred: the device id could not be read from the Keychain.")
    return null
}

/** The id read above goes out, whatever a second read inside the client would say. */
internal fun AuthService.refreshRequest(body: ByteArray, deviceID: String): APIRequest<NativeLoginResponse> = APIRequest<NativeLoginResponse>(
    method = HTTPMethod.post,
    path = "/api/auth/refresh",
    body = body,
    extraHeaders = mapOf("X-Device-Id" to deviceID),
    maxRetries = 0,
    failFast = true,
)

/** Another refresh of this session was faster. Whoever sent it stores the new pair; this one takes it over. */
internal suspend fun AuthService.adoptWinnerOfRefreshRace(
    sentRefreshToken: String,
    generation: Long,
    winnerWriteWait: Duration = 300.milliseconds,
): RefreshOutcome {
    // After a sign-out in between the stored pair is not this session's.
    fun rotated(): Boolean {
        if (generation != credentialPersistenceGeneration) return false
        val stored = keychain.getString(KeychainKey.refreshToken) ?: return false
        return stored != sentRefreshToken
    }
    if (rotated()) return RefreshOutcome.refreshed
    delay(winnerWriteWait)
    if (rotated()) return RefreshOutcome.refreshed
    HLLog.auth.notice("Refresh superseded; the winner's pair is not stored yet, session kept.")
    return RefreshOutcome.transient
}
