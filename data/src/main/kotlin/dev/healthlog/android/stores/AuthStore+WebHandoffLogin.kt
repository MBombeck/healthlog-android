package dev.healthlog.android.stores

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.OidcAuthOutcome
import dev.healthlog.android.services.OidcPKCE
import dev.healthlog.android.services.WebLoginCallback
import dev.healthlog.android.services.WebLoginNativeFlow
import dev.healthlog.android.services.WebLoginRedirectPolicy
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** Sign-in on the server's own page, in the browser. Every dead end opens the password form. */
suspend fun AuthStore.loginWithWebLogin() {
    val authenticator = oidcAuthenticator
    if (authenticator == null) {
        publishError(HLError.Unknown(localized("onboarding.sso.unavailable")))
        HLLog.auth.error("Web-login requested but no web-auth driver is wired")
        return
    }
    val attempt = beginAuthAttempt()
    try {
        val pkce = OidcPKCE.generate()
        val baseURL = AppEnvironment.currentBaseURL(keychain = keychain)
        if (baseURL == null) {
            failAttempt(HLError.ServerNotConfigured, `for` = attempt)
            return
        }
        val loginURL = WebLoginNativeFlow.loginURL(baseURL, pkce.codeChallenge)
        if (loginURL == null) {
            failAttempt(HLError.Unknown(localized("onboarding.webLogin.error.generic")), `for` = attempt)
            return
        }
        when (val outcome = authenticator.authenticate(loginURL, callbackScheme = WebLoginNativeFlow.callbackScheme)) {
            is OidcAuthOutcome.Canceled -> {
                acceptBenignCancellation(attempt)
                // Closed perhaps because it showed an error.
                revealPasswordFallback(attempt)
            }
            is OidcAuthOutcome.Failed -> {
                failAttempt(HLError.Unknown(localized("onboarding.webLogin.error.generic")), `for` = attempt)
                revealPasswordFallback(attempt)
                HLLog.auth.warning("Web-login web-auth session failed to complete")
            }
            is OidcAuthOutcome.Callback -> {
                // An address instead of an answer: the server sent the browser where it cannot go.
                if (WebLoginRedirectPolicy.isDeadEnd(target = outcome.url, configuredHost = baseURL.hostName)) {
                    failAttempt(HLError.Unknown(localized("onboarding.webLogin.error.deadEnd")), `for` = attempt)
                    revealPasswordFallback(attempt)
                    HLLog.auth.warning("Web-login ended on a non-routable host")
                    return
                }
                handleWebLoginCallback(outcome.url, pkce.codeVerifier, attempt)
            }
        }
    } finally {
        finishAuthAttempt(attempt)
    }
}

internal suspend fun AuthStore.handleWebLoginCallback(url: URL, codeVerifier: String, attempt: AuthStore.AuthAttempt? = null) {
    if (!beginAuthenticationTransition()) return
    val leg = attempt ?: beginAuthAttempt()
    try {
        when (val callback = WebLoginCallback.parse(url)) {
            is WebLoginCallback.Code -> try {
                acceptSession(auth.webLoginTokenExchange(callback.code, codeVerifier), `for` = leg)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: HLError.Canceled) {
                acceptBenignCancellation(leg)
            } catch (_: HLError.MfaEnrollmentRequired) {
                // The password form would meet the same refusal.
                failAttempt(HLError.MfaEnrollmentRequired, `for` = leg)
            } catch (error: Exception) {
                failAttempt(HLError.Unknown(localized("onboarding.webLogin.exchangeFailed")), `for` = leg)
                revealPasswordFallback(leg)
                HLLog.auth.error("Web-login token exchange failed: ${(error as? HLError)?.logLabel ?: "unknown"}")
            }
            is WebLoginCallback.Error -> {
                failAttempt(HLError.Unknown(callback.reason.localizedMessage), `for` = leg)
                revealPasswordFallback(leg)
                HLLog.auth.warning("Web-login callback error: ${callback.reason.logLabel}")
            }
            is WebLoginCallback.Unrecognized -> {
                failAttempt(HLError.Unknown(localized("onboarding.webLogin.error.generic")), `for` = leg)
                revealPasswordFallback(leg)
                HLLog.auth.warning("Web-login callback carried no recognised parameters")
            }
        }
    } finally {
        if (attempt == null) finishAuthAttempt(leg)
        finishAuthenticationTransition()
    }
}
