package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountDeletionReceipt
import dev.healthlog.android.models.User
import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.LoginOutcome
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.services.OidcAuthOutcome
import dev.healthlog.android.services.OidcAuthenticating
import dev.healthlog.android.services.OidcCallback
import dev.healthlog.android.services.OidcNativeFlow
import dev.healthlog.android.services.OidcPKCE
import dev.healthlog.android.services.OidcReturnRoute
import dev.healthlog.android.services.deleteAccount
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** Who is signed in, and every way in and out. The account boundary is held for each of them. */
class AuthStore(
    internal val auth: AuthService,
    internal val keychain: KeychainStoring,
    internal val authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry = AuthenticatedSessionLeaseRegistry(),
    internal val defaults: UserDefaults = UserDefaults.standard,
) {
    private var phaseState: Phase by mutableStateOf(Phase.Unknown)

    /** Changing the account here is what opens and closes the session for every store. */
    var phase: Phase
        get() = phaseState
        private set(value) {
            val previousOwner = sessionOwner(`in` = phaseState)
            phaseState = value
            val currentOwner = sessionOwner(`in` = value)
            if (currentOwner == previousOwner) return
            if (currentOwner != null) {
                deletionReceipt = null
                authSessionGeneration += 1
                activateAuthenticatedSession(ownerID = currentOwner)
            } else {
                invalidateAuthenticatedSession()
            }
        }
    var lastError: HLError? by mutableStateOf(null)
        private set

    /** What the server said about the account just deleted, for the sign-in page. The next sign-in clears it. */
    var deletionReceipt: AccountDeletionReceipt? by mutableStateOf(null)
    var isWorking by mutableStateOf(false)
        private set

    /** The browser led nowhere, so the password form belongs on the page. */
    var passwordFallbackRevealed by mutableStateOf(false)
        private set

    /** Counts the admitted accounts. */
    internal var authSessionGeneration = 0L
        private set

    /** Counts the attempts. Only the newest one may say anything. */
    internal var authAttemptGeneration = 0L
    internal val accountBoundaryTransition = AuthAccountBoundaryTransition()

    /** At start. Reads the device and asks nobody. */
    suspend fun bootstrap() {
        if (!beginAuthenticationTransition()) return
        try {
            // Locked is no answer.
            if (keychainIsSealed()) return
            val id = storedUserID()
            if (auth.isAuthenticated && id != null) {
                phase = Phase.Authenticated(storedUser(id))
                return
            }
            phase = Phase.Unauthenticated
        } finally {
            finishAuthenticationTransition()
        }
    }

    suspend fun login(email: String, password: String) {
        if (!beginAuthenticationTransition()) return
        try {
            runAttempt(classify = this::failPasswordLogin) { attempt ->
                when (val outcome = auth.login(email, password)) {
                    is LoginOutcome.Session -> acceptSession(outcome.session, `for` = attempt)
                    is LoginOutcome.MfaRequired -> acceptMfaChallenge(outcome.ticket, outcome.methods, `for` = attempt)
                }
            }
        } finally {
            finishAuthenticationTransition()
        }
    }

    // MARK: - MFA

    /** Good for five minutes and one use. In memory only, never logged. */
    private var mfaTicket: String? = null
    private var mfaTicketIssuedAt: Instant? = null
    var mfaChallenge: MfaChallenge? by mutableStateOf(null)
        private set

    private val isMfaTicketExpired: Boolean
        get() = mfaTicketIssuedAt?.let { HLClock.now().timeIntervalSince(it) > mfaTicketLifetime } ?: true

    internal fun beginMfaChallenge(ticket: String, methods: List<MfaMethod>) {
        mfaTicket = ticket
        mfaTicketIssuedAt = HLClock.now()
        mfaChallenge = MfaChallenge(methods)
    }

    internal fun clearMfaState() {
        mfaTicket = null
        mfaTicketIssuedAt = null
        mfaChallenge = null
    }

    /** Back to a clean form. */
    fun cancelMFA() {
        clearMfaState()
        lastError = null
    }

    /** The sheet went away. An error set just before stays readable on the form. */
    fun dismissMfaChallenge() = clearMfaState()

    suspend fun verifyMFA(method: MfaMethod, code: String, rememberDevice: Boolean = false) {
        if (!beginAuthenticationTransition()) return
        try {
            val ticket = mfaTicket
            if (ticket == null || isMfaTicketExpired) {
                failMfaTicketExpired()
                return
            }
            runAttempt(classify = this::handleMfaVerifyFailure) { attempt ->
                val session = auth.verifyMFA(ticket, method, code, rememberDevice = method != MfaMethod.recovery && rememberDevice)
                acceptSession(session, `for` = attempt)
            }
        } finally {
            finishAuthenticationTransition()
        }
    }

    /** The server says 401 for a wrong code and for a dead ticket. Only the second ends the challenge. */
    private fun handleMfaVerifyFailure(err: HLError, attempt: AuthAttempt) {
        if (!isCurrent(attempt)) return
        if (indicatesDeadMfaTicket(err)) {
            failMfaTicketExpired()
            return
        }
        failAttempt(err, `for` = attempt)
        HLLog.auth.error("MFA verify failed")
    }

    private fun failMfaTicketExpired() {
        clearMfaState()
        lastError = HLError.Unknown(localized("onboarding.mfa.expired"))
        HLLog.auth.warning("MFA ticket expired, back to the password form")
    }

    suspend fun register(email: String, username: String, password: String, inviteToken: String? = null, setupToken: String? = null) {
        if (!beginAuthenticationTransition()) return
        try {
            runAttempt { attempt ->
                acceptSession(auth.register(email, username, password, inviteToken = inviteToken, setupToken = setupToken), `for` = attempt)
            }
        } finally {
            finishAuthenticationTransition()
        }
    }

    // MARK: - Publication funnels

    internal fun admitAuthenticating(user: User) {
        phase = Phase.Authenticating(user)
    }

    internal fun publishWorkingState(working: Boolean) {
        isWorking = working
    }

    internal fun publishError(error: HLError?) {
        lastError = error
    }

    internal fun publishPasswordFallbackRevealed(revealed: Boolean) {
        passwordFallbackRevealed = revealed
    }

    // MARK: - OIDC SSO

    /** The driver, set by the app. */
    var oidcAuthenticator: OidcAuthenticating? = null

    /** Sign-in at the identity provider, in the browser. */
    suspend fun loginWithSSO(returnPath: String? = null) {
        val authenticator = oidcAuthenticator
        if (authenticator == null) {
            lastError = HLError.Unknown(localized("onboarding.sso.unavailable"))
            HLLog.auth.error("SSO login requested but no OIDC authenticator is wired")
            return
        }
        // The browser holds no boundary. A second attempt may begin while this one is open.
        val attempt = beginAuthAttempt()
        try {
            val pkce = OidcPKCE.generate()
            val baseURL = AppEnvironment.currentBaseURL(keychain = keychain)
            if (baseURL == null) {
                failAttempt(HLError.ServerNotConfigured, `for` = attempt)
                return
            }
            val route = OidcReturnRoute.resolve(serverURL = baseURL, serverReturnPath = returnPath)
            val loginURL = OidcNativeFlow.loginURL(baseURL, pkce.codeChallenge, returnRoute = route)
            if (loginURL == null) {
                failAttempt(HLError.Unknown(localized("onboarding.sso.error.generic")), `for` = attempt)
                return
            }
            when (val outcome = authenticator.authenticate(loginURL, returnRoute = route)) {
                is OidcAuthOutcome.Canceled -> acceptBenignCancellation(attempt)
                is OidcAuthOutcome.Failed -> {
                    failAttempt(HLError.Unknown(localized("onboarding.sso.error.generic")), `for` = attempt)
                    HLLog.auth.warning("SSO web-auth session failed to complete")
                }
                is OidcAuthOutcome.Callback -> handleSSOCallback(outcome.url, pkce.codeVerifier, attempt)
            }
        } finally {
            finishAuthAttempt(attempt)
        }
    }

    /** The code is exchanged once. Neither it nor the verifier is ever logged. */
    internal suspend fun handleSSOCallback(url: URL, codeVerifier: String, attempt: AuthAttempt? = null) {
        if (!beginAuthenticationTransition()) return
        val leg = attempt ?: beginAuthAttempt()
        try {
            when (val callback = OidcCallback.parse(url)) {
                is OidcCallback.Code -> try {
                    acceptSession(auth.oidcNativeTokenExchange(callback.code, codeVerifier), `for` = leg)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: HLError.Canceled) {
                    acceptBenignCancellation(leg)
                } catch (error: Exception) {
                    failSSOTokenExchange(error, `for` = leg)
                }
                is OidcCallback.Mfa -> acceptMfaChallenge(callback.ticket, callback.methods, `for` = leg)
                is OidcCallback.Error -> {
                    failAttempt(HLError.Unknown(callback.reason.localizedMessage), `for` = leg)
                    HLLog.auth.warning("SSO callback error: ${callback.reason.logLabel}")
                }
                is OidcCallback.Unrecognized -> {
                    failAttempt(HLError.Unknown(localized("onboarding.sso.error.generic")), `for` = leg)
                    HLLog.auth.warning("SSO callback carried no recognised parameters")
                }
            }
        } finally {
            if (attempt == null) finishAuthAttempt(leg)
            finishAuthenticationTransition()
        }
    }

    /** After a change of the server took the old session down. */
    fun returnToSignIn() {
        phase = Phase.Unauthenticated
    }

    /** The setup behind the sign-in is done. */
    fun completeOnboarding() {
        val user = (phase as? Phase.Authenticating)?.user ?: return
        phase = Phase.Authenticated(user)
        onSignedInHook?.let { hook -> Task { hook() } }
    }

    /** What waited in the outbox since the last sign-out goes now. */
    var onSignedInHook: (suspend () -> Unit)? = null

    /** The boundary is held until everything of the account is gone. */
    suspend fun logout() {
        if (!beginAuthenticationTransition()) return
        try {
            runWorkable {
                // Nothing under way may write into a session that is closing.
                invalidateAuthenticatedSession()
                onBeforeRemoteSignOut?.invoke()
                auth.logout()
                onPostLogoutHook?.invoke()
                clearPendingWebDeletion()
                phase = Phase.Unauthenticated
            }
        } finally {
            finishAuthenticationTransition()
        }
    }

    /** Deletes the account at the server, then everything of it on this device. Whether it went through. */
    suspend fun deleteAccount(): Boolean {
        if (!beginDeletedAccountTransition()) return false
        try {
            var ok = false
            runWorkable {
                deletionReceipt = auth.deleteAccount()
                invalidateAuthenticatedSession()
                localCleanupHook?.invoke()
                clearPendingWebDeletion()
                phase = Phase.Unauthenticated
                ok = true
            }
            return ok
        } finally {
            finishDeletedAccountTransition()
        }
    }

    /** The wipe of the device after the account is gone. */
    var localCleanupHook: (suspend () -> Unit)? = null

    internal suspend fun runDeletedAccountOwnerCleanup(previousOwner: String?) {
        onLogoutCleanup?.invoke(previousOwner)
    }

    internal fun completeDeletedAccountBoundary() {
        phase = Phase.Unauthenticated
    }

    /** The wipe of the device, `AppContainer.performFullLocalLogout`. */
    var onPostLogoutHook: (suspend () -> Unit)? = null

    /** The account's last word, while its credentials still count. */
    var onBeforeRemoteSignOut: (suspend () -> Unit)? = null

    internal fun shouldBeginUnauthorizedTeardown(): Boolean =
        !deletionOwnsAccountBoundary && (phase is Phase.Authenticated || phase is Phase.Authenticating)

    /** The server refused the session for good. */
    suspend fun handleUnauthorized(): Boolean {
        if (deletionOwnsAccountBoundary) return false
        if (phase !is Phase.Authenticated && phase !is Phase.Authenticating) return true
        invalidateAuthenticatedSession()
        // Read before it is gone: the wipe needs to know whose it is.
        val previousUserID = keychain.getString(KeychainKey.userID)
        tryOrNull { auth.invalidateAndWipeSessionCredentials() }
        onLogoutCleanup?.invoke(previousUserID)
        phase = Phase.Unauthenticated
        HLLog.auth.warning("Session expired, token removed")
        return true
    }

    /** What belongs to one account and to no store. Gets the id of the one that leaves. */
    fun setOnLogoutCleanup(cleanup: (suspend (String?) -> Unit)?) {
        onLogoutCleanup = cleanup
    }

    private var onLogoutCleanup: (suspend (String?) -> Unit)? = null

    private suspend fun runWorkable(block: suspend () -> Unit) {
        isWorking = true
        lastError = null
        try {
            block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: HLError.Canceled) {
            HLLog.auth.debug("Auth flow cancelled by the user")
        } catch (err: HLError) {
            lastError = err
            HLLog.auth.error("Auth error: ${err.logLabel}")
        } catch (_: Exception) {
            lastError = HLError.Unknown(localized("Something went wrong. Please try again."))
            HLLog.auth.error("Unknown auth error")
        } finally {
            isWorking = false
        }
    }

    /** The form changed, so the refusal of the last attempt no longer describes it. */
    fun clearErrorOnEdit() {
        if (lastError != null && !isWorking) lastError = null
    }

    /** At the start of the process, before any page. Anything unclear is left to [bootstrap]. */
    internal fun restoreStoredSessionAtLaunch(): Boolean {
        if (phase !is Phase.Unknown || !accountBoundaryTransition.isIdle || !auth.isAuthenticated) return false
        val id = storedUserID() ?: return false
        phase = Phase.Authenticated(storedUser(id))
        return true
    }

    private fun storedUserID(): String? = keychain.getString(KeychainKey.userID)?.takeIf { it.trimmingWhitespacesAndNewlines().isNotEmpty() }

    private fun storedUser(id: String) =
        User(id = id, displayName = keychain.getString(KeychainKey.userDisplayName), createdAt = HLClock.now())

    sealed interface Phase {
        data object Unknown : Phase
        data object Unauthenticated : Phase

        /** Signed in, with the setup still ahead. */
        data class Authenticating(val user: User) : Phase
        data class Authenticated(val user: User) : Phase

        /** Whether the lock of the app stands before it. */
        val isUnlockEligible: Boolean
            get() = this is Authenticated
    }

    /** From `AuthStore+MFAChallenge.swift`. */
    data class MfaChallenge(val methods: List<MfaMethod>) {
        val offersRecovery: Boolean
            get() = MfaMethod.recovery in methods
        val offersWebAuthn: Boolean
            get() = MfaMethod.webauthn in methods
    }

    /** One try to get in. It counts while nothing newer began and nobody else got in. From `AuthStore+Phase.swift`. */
    internal data class AuthAttempt(val generation: Long, val entryPhase: Phase, val admissionGeneration: Long)

    companion object {
        /** Seconds. */
        private const val mfaTicketLifetime = 5.0 * 60

        /** Signed in from the moment the token is stored. */
        internal fun sessionOwner(`in`: Phase): String? = when (`in`) {
            is Phase.Authenticated -> `in`.user.id
            is Phase.Authenticating -> `in`.user.id
            is Phase.Unknown, is Phase.Unauthenticated -> null
        }
    }
}

// omitted: endDemoInstead: signing out of the demonstration ends it; it has its own package
// omitted: verifyMFAWithSecurityKey, loginWithPasskey, normalizePasskeyError: passkeys and security keys are used in the browser
// omitted: applySharingRecoveryUser, sharingScopeCleanupHook: another person's record, with its own package
// inlined: webDeletionClock: HLClock
// omitted: didAttemptUserIDRecovery: repairs an id that iOS 1.1 lost
// omitted: setPhaseForTesting: tests go through the server

/** The shared record the session acts in. Null on the person's own. */
val AuthStore.activeSharedRecord: AccountAccessEntry?
    get() = (phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active
