package dev.healthlog.android.stores

import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant

/** The Keystore does not answer yet. That is no "nobody is signed in". */
internal fun AuthStore.keychainIsSealed(): Boolean {
    if (keychain.readData(KeychainKey.authToken) !is KeychainRead.Unavailable) return false
    HLLog.auth.notice("bootstrap: Keychain not readable yet, session left undecided")
    return true
}

/** When the session ends within the next seven days. */
fun AuthStore.sessionEndingSoon(now: Instant = HLClock.now()): Instant? = AuthService.sessionEndingSoon(keychain, now)

internal fun AuthStore.failSSOTokenExchange(error: Exception, `for`: AuthStore.AuthAttempt) {
    if (error is HLError.MfaEnrollmentRequired) {
        failAttempt(HLError.MfaEnrollmentRequired, `for`)
        return
    }
    failAttempt(HLError.Unknown(localized("onboarding.sso.exchangeFailed")), `for`)
    HLLog.auth.error("SSO token exchange failed: ${(error as? HLError)?.logLabel ?: "unknown"}")
}
