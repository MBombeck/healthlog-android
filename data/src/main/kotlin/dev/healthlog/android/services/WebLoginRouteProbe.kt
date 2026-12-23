package dev.healthlog.android.services

import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.url
import dev.healthlog.android.util.withQueryItems
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The entry of the sign-in in the browser. */
object WebLoginRoute {
    const val path = "/api/auth/native/login"

    fun loginURL(baseURL: URL, codeChallenge: String): URL? =
        baseURL.appendingPathComponent(path).withQueryItems(listOf("code_challenge" to codeChallenge))
}

/** Whether a browser on this device gets anywhere from there. Not a statement about a version. */
sealed interface WebLoginRouteStatus {
    /** The only one that offers the button. */
    data object Available : WebLoginRouteStatus
    data object VersionTooOld : WebLoginRouteStatus
    data object RouteMissing : WebLoginRouteStatus

    /** The server sends the browser to an address that only it knows, such as `https://0.0.0.0:3000`. */
    data class DeadEndRedirect(val host: String) : WebLoginRouteStatus
    data object Unreachable : WebLoginRouteStatus
    data object NotConfigured : WebLoginRouteStatus

    val isAvailable: Boolean
        get() = this == Available

    /** Never names the host. */
    val logLabel: String
        get() = when (this) {
            is Available -> "available"
            is VersionTooOld -> "version_too_old"
            is RouteMissing -> "route_missing"
            is DeadEndRedirect -> "dead_end_redirect"
            is Unreachable -> "unreachable"
            is NotConfigured -> "not_configured"
        }
}

/** Another host is fine, it may be the identity provider. An address nobody can reach is not. */
object WebLoginRedirectPolicy {
    internal val nonRoutableHosts: Set<String> = setOf("0.0.0.0", "::", "0:0:0:0:0:0:0:0", "127.0.0.1", "::1", "localhost")

    fun isDeadEnd(target: URL?, configuredHost: String?): Boolean {
        val host = target?.hostName?.lowercase() ?: return false
        if (!configuredHost.isNullOrEmpty() && host == configuredHost.lowercase()) return false
        return host in nonRoutableHosts || host == "invalid" || host.endsWith(".invalid")
    }
}

interface WebLoginRouteProbing {
    suspend fun probeWebLoginRoute(codeChallenge: String): WebLoginRouteStatus = WebLoginRouteStatus.Unreachable
}

/** Asks the entry where it leads. */
internal suspend fun APIClient.probeWebLogin(codeChallenge: String): WebLoginRouteStatus = withContext(isolation) {
    val baseURL = environment.baseURL ?: return@withContext WebLoginRouteStatus.NotConfigured
    val request = URLRequest(WebLoginRoute.loginURL(baseURL, codeChallenge) ?: return@withContext WebLoginRouteStatus.NotConfigured)
    applySessionHeaders(to = request)
    request.ignoresCache = true
    request.timeoutInterval = 8.0
    environment.applyAccessHeaders(to = request)
    try {
        val (_, http) = session.data(request)
        APIClient.classify(http, configuredHost = baseURL.hostName)
    } catch (error: URLError) {
        APIClient.classify(error, configuredHost = baseURL.hostName)
    }
}

internal fun APIClient.Companion.classify(response: HTTPURLResponse, configuredHost: String?): WebLoginRouteStatus {
    if (response.statusCode == 404 || response.statusCode == 405) return WebLoginRouteStatus.RouteMissing
    val location = response.value(forHTTPHeaderField = "Location")?.let { raw ->
        response.url?.absoluteString?.toHttpUrlOrNull()?.resolve(raw)?.toString()?.let(::url)
    }
    for (candidate in listOf(location, response.url)) {
        if (WebLoginRedirectPolicy.isDeadEnd(candidate, configuredHost)) return WebLoginRouteStatus.DeadEndRedirect(candidate?.hostName.orEmpty())
    }
    return if (response.statusCode in 200..399) WebLoginRouteStatus.Available else WebLoginRouteStatus.Unreachable
}

internal fun APIClient.Companion.classify(transportError: URLError, configuredHost: String?): WebLoginRouteStatus =
    if (WebLoginRedirectPolicy.isDeadEnd(transportError.failingURL, configuredHost)) {
        WebLoginRouteStatus.DeadEndRedirect(transportError.failingURL?.hostName.orEmpty())
    } else {
        WebLoginRouteStatus.Unreachable
    }
