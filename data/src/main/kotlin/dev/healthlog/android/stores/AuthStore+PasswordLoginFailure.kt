package dev.healthlog.android.stores

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale
import kotlin.math.ceil

/** A refused password is no expired session. */
internal fun AuthStore.failPasswordLogin(error: HLError, attempt: AuthStore.AuthAttempt) {
    failAttempt(AuthStore.passwordLoginFailure(error), `for` = attempt)
    HLLog.auth.error("Password sign-in failed: ${error.logLabel}")
}

/** What the form says about it. */
internal fun AuthStore.Companion.passwordLoginFailure(error: HLError): HLError = when {
    error is HLError.Unauthorized -> invalidCredentials(code = null)
    error is HLError.RateLimited -> rateLimitedSignIn(error.retryAfter)
    error !is HLError.Server || error.fromElsewhere -> error
    error.refuses(401, 422) -> invalidCredentials(error.code)
    error.status == 429 -> rateLimitedSignIn(retryAfter = null)
    error.status == 403 && error.code == "oidc_only" ->
        HLError.Server(403, "oidc_only", localized("onboarding.auth.error.passwordLoginDisabled"))
    else -> error
}

/** With the wait of the server, when it named one. */
internal fun AuthStore.Companion.rateLimitedSignIn(retryAfter: Double?): HLError {
    if (retryAfter == null || retryAfter <= 0 || !retryAfter.isFinite()) {
        return HLError.Server(429, null, localized("onboarding.auth.error.rateLimited"))
    }
    return HLError.Server(429, null, localized("onboarding.auth.error.rateLimitedRetry %@", signInRetryWait(retryAfter)))
}

/** "30 seconds", from a minute on whole minutes rounded up: never less than the server means. */
internal fun AuthStore.Companion.signInRetryWait(seconds: Double, locale: Locale = Locale.getDefault()): String {
    val whole = ceil(seconds).toInt()
    if (whole < 60) return LocaleFormats.current.wideDuration(whole, LocaleFormats.DurationUnit.seconds, locale)
    return LocaleFormats.current.wideDuration((whole + 59) / 60, LocaleFormats.DurationUnit.minutes, locale)
}

private fun invalidCredentials(code: String?): HLError = HLError.Server(401, code, localized("onboarding.auth.error.invalidCredentials"))
