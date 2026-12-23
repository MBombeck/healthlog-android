package dev.healthlog.android.services

import dev.healthlog.android.util.URL
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.nilIfEmpty
import dev.healthlog.android.util.queryItems

/** Why the sign-in in the browser came back without a code. */
sealed interface WebLoginErrorReason {
    data object InvalidState : WebLoginErrorReason
    data object NoSession : WebLoginErrorReason

    /** Signed in, but not just now. The server wants to see it again. */
    data object StaleSession : WebLoginErrorReason
    data object RateLimited : WebLoginErrorReason
    data class Unknown(val raw: String) : WebLoginErrorReason

    val localizedMessage: String
        get() = when (this) {
            is InvalidState -> localized("onboarding.webLogin.error.invalidState")
            is NoSession -> localized("onboarding.webLogin.error.noSession")
            is StaleSession -> localized("onboarding.webLogin.error.staleSession")
            is RateLimited -> localized("onboarding.webLogin.error.rateLimited")
            is Unknown -> localized("onboarding.webLogin.error.generic")
        }

    val logLabel: String
        get() = when (this) {
            is InvalidState -> "invalid_state"
            is NoSession -> "no_session"
            is StaleSession -> "stale_session"
            is RateLimited -> "rate_limited"
            is Unknown -> "unknown"
        }

    companion object {
        fun of(raw: String): WebLoginErrorReason = when (raw) {
            "invalid_state" -> InvalidState
            "no_session" -> NoSession
            "stale_session" -> StaleSession
            "rate_limited" -> RateLimited
            else -> Unknown(raw)
        }
    }
}

/** What `healthlog://login-callback?…` brought back. A second factor was asked for in the browser. */
sealed interface WebLoginCallback {
    /** To be exchanged once. Sensitive. */
    data class Code(val code: String) : WebLoginCallback
    data class Error(val reason: WebLoginErrorReason) : WebLoginCallback
    data object Unrecognized : WebLoginCallback

    companion object {
        /** The host tells it from the return of an identity provider, which has the same scheme. */
        fun parse(url: URL): WebLoginCallback {
            if (url.hostName != WebLoginNativeFlow.callbackHost) return Unrecognized
            val items = url.queryItems
            fun value(name: String): String? = items.firstOrNull { it.first == name }?.second?.nilIfEmpty
            value("error")?.let { return Error(WebLoginErrorReason.of(raw = it)) }
            value("code")?.let { return Code(it) }
            return Unrecognized
        }
    }
}

object WebLoginNativeFlow {
    const val callbackScheme = "healthlog"
    const val callbackHost = "login-callback"

    fun loginURL(baseURL: URL, codeChallenge: String): URL? = WebLoginRoute.loginURL(baseURL, codeChallenge)
}
