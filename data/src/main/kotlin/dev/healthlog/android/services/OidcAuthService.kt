package dev.healthlog.android.services

import dev.healthlog.android.util.URL

/** How a visit to the browser ended. */
sealed interface OidcAuthOutcome {
    /** The address that came back, to be read with [OidcCallback] or [WebLoginCallback]. */
    data class Callback(val url: URL) : OidcAuthOutcome

    /** The person closed the page. No error. */
    data object Canceled : OidcAuthOutcome
    data object Failed : OidcAuthOutcome
}

/**
 * Opens the sign-in page in the browser and waits for its answer. The driver
 * stands in `:platform`. Swift hands the window along; on Android the driver
 * finds the page to come back to by itself.
 */
interface OidcAuthenticating {
    suspend fun authenticate(loginURL: URL, callbackScheme: String): OidcAuthOutcome

    /** One that never learned the https return fails instead of waiting for ever. */
    suspend fun authenticate(loginURL: URL, returnRoute: OidcReturnRoute): OidcAuthOutcome =
        returnRoute.customScheme?.let { authenticate(loginURL, callbackScheme = it) } ?: OidcAuthOutcome.Failed
}

/** For UI tests: no page opens. */
class StubbedWebAuthenticationOutcome(private val outcome: OidcAuthOutcome) : OidcAuthenticating {
    override suspend fun authenticate(loginURL: URL, callbackScheme: String): OidcAuthOutcome = outcome
}
