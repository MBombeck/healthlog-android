package dev.healthlog.android.services

import dev.healthlog.android.util.URL

/**
 * The sign-in at WHOOP, in the browser over the app. Today the server ends it
 * on a page of its own, so nothing comes back and the person closes the page;
 * the store then asks how it went. A server that comes back to the app is
 * understood already.
 */
class WhoopConnectService(private val driver: OidcAuthenticating) : WhoopConnecting {
    override suspend fun connect(connectURL: URL): WhoopConnectOutcome = when (val outcome = driver.authenticate(connectURL, callbackScheme = CALLBACK_SCHEME)) {
        is OidcAuthOutcome.Callback -> WhoopConnectOutcome.from(callbackURL = outcome.url) ?: WhoopConnectOutcome.Canceled
        is OidcAuthOutcome.Canceled -> WhoopConnectOutcome.Canceled
        is OidcAuthOutcome.Failed -> WhoopConnectOutcome.Failed(reason = "connect")
    }

    private companion object {
        const val CALLBACK_SCHEME = "healthlog"
    }
}

// omitted: shared, session, presentationAnchor, presentationContextProvider, prefersEphemeralWebBrowserSession: the driver of the sign-in keeps the one visit
