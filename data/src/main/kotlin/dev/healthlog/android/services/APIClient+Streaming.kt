package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RateLimitDelay
import dev.healthlog.android.util.URLRequest
import kotlinx.coroutines.flow.Flow

/**
 * The body of [APIClient.streamLines]. Never sent a second time by itself, but
 * for one case: a 401 arrives before any line has reached the caller, so a
 * renewed bearer repeats nothing.
 */
internal suspend fun APIClient.openLines(request: APIRequest<ByteArray>): Flow<String> {
    if (request.method != HTTPMethod.get) invalidateAuthMeSnapshot()
    refuseWhileMfaEnrollmentHeld(request.path, request.method, request.body)
    var urlRequest = buildURLRequest(request)
    val transport = when {
        request.failFast -> authSession
        request.streaming -> streamingSession
        else -> session
    }
    val budget = APIClient.UnauthorizedBudget(userID = keychain.getString(KeychainKey.userID))
    var opened = openStream(urlRequest, transport)
    while (opened.http.statusCode == 401) {
        val refusal = opened.body()
        // A proxy's 401 says nothing about the session.
        if (HLError.isFromElsewhere(401, body = refusal)) recordingFailure(request.method, request.path, opened.http, refusal) { ensureSuccess(opened.http, refusal) }
        urlRequest = retryAfterUnauthorized(request, urlRequest, budget, refusal)
            ?: throw if (isMfaEnrollmentHeldNow()) HLError.MfaEnrollmentRequired else HLError.Unauthorized
        opened = openStream(urlRequest, transport)
    }
    val http = opened.http
    if (http.statusCode == 429) {
        opened.close()
        throw HLError.RateLimited(retryAfter = RateLimitDelay.seconds(from = http, body = null))
    }
    if (http.statusCode !in 200..299) {
        val collected = opened.body()
        recordingFailure(request.method, request.path, http, collected) {
            ensureSuccess(http, collected)
            throw HLError.Server(http.statusCode, code = null, message = "")
        }
    }
    return opened.lines
}

private suspend fun APIClient.openStream(urlRequest: URLRequest, on: URLSession): URLSession.StreamedAnswer = try {
    on.stream(urlRequest)
} catch (error: URLError) {
    throw mapURLError(error)
}
