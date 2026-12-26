package dev.healthlog.android.services

import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.value
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.async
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
    path = AuthService.refreshPath,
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

/** A fixed name, never data. */
internal const val refreshLeaseName = "auth.refresh"

/**
 * The refresh in a task of its own, so whoever gives up waiting does not throw
 * the answer away: with it would go the only token that still works. Without a
 * lease nothing is sent. The session stays, and the next 401 tries again.
 */
internal suspend fun AuthService.leasedRefresh(
    req: APIRequest<NativeLoginResponse>,
    sentRefreshToken: String,
    generation: Long,
): RefreshOutcome {
    val leased = tryOrNull {
        refreshLease.withLease(named = refreshLeaseName) {
            tasks.async { sendRefresh(req, sentRefreshToken, generation) }.value()
        }
    }
    if (leased == null) {
        HLLog.auth.notice("Refresh deferred: no background execution time was granted.")
        return RefreshOutcome.transient
    }
    return leased
}
