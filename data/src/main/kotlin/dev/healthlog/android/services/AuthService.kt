package dev.healthlog.android.services

import dev.healthlog.android.models.AuthSession
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.User
import dev.healthlog.android.repositories.BackgroundExecutionLeasing
import dev.healthlog.android.repositories.UnconditionalBackgroundExecutionLease
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The second factors a password sign-in may ask for. One this app does not know is left out. */
enum class MfaMethod(override val rawValue: String) : RawRepresentable {
    totp("totp"),
    recovery("recovery"),
    webauthn("webauthn"),
}

/** `POST /api/auth/login` answers with a session or with the question for the second factor. */
sealed interface LoginOutcome {
    data class Session(val session: AuthSession) : LoginOutcome
    data class MfaRequired(val ticket: String, val methods: List<MfaMethod>) : LoginOutcome
}

/** Signing in, renewing and ending the session. An actor in Swift. */
class AuthService(
    internal val api: APIClientProtocol,
    internal val keychain: KeychainStoring,
    /** Time around a refresh. The server spends the token with the call: an app stopped before the new pair is stored is signed out by the next one. */
    internal val refreshLease: BackgroundExecutionLeasing = UnconditionalBackgroundExecutionLease(),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    internal val isolation = dispatcher.limitedParallelism(1)
    internal val tasks = CoroutineScope(SupervisorJob() + dispatcher)

    /** Counts the ends of sessions. A refresh that began before one must not store what it brings. */
    internal var credentialPersistenceGeneration = 0L
        private set

    /** Remembered for the host it was measured against. */
    internal var cachedWebLoginRouteStatus: Pair<String?, WebLoginRouteStatus>? = null

    val isAuthenticated: Boolean
        get() = keychain.getString(KeychainKey.authToken) != null

    // MARK: - Email/Password

    @Serializable
    private data class LoginBody(val email: String, val password: String)

    suspend fun login(email: String, password: String): LoginOutcome = withContext(isolation) {
        // Never repeated: the server allows five in a quarter of an hour.
        val req = APIRequest.post<NativeLoginResponse, _>("/api/auth/login", LoginBody(email, password), maxRetries = 0, failFast = true)
        val issuer = credentialIssuer()
        val (payload, meta) = api.sendEnvelope(req)
        if (meta?.mfaRequired == true) {
            // A challenge without a ticket is a broken answer, not a wrong password.
            val ticket = meta.mfaTicket ?: throw HLError.Unknown(localized("auth.error.incompleteResponse"))
            return@withContext LoginOutcome.MfaRequired(ticket, meta.methods.orEmpty().mapNotNull { MfaMethod.entries.fromRawValue(it) })
        }
        val session = (payload ?: throw HLError.Unknown(localized("auth.error.incompleteResponse"))).asAuthSession()
        persist(session, issuedBy = issuer)
        LoginOutcome.Session(session)
    }

    @Serializable
    private data class VerifyBody(val mfaTicket: String, val method: String, val code: String, val rememberDevice: Boolean? = null)

    /** A code of the app or a recovery code. */
    suspend fun verifyMFA(ticket: String, method: MfaMethod, code: String, rememberDevice: Boolean = false): AuthSession = withContext(isolation) {
        val body = VerifyBody(
            mfaTicket = ticket,
            method = if (method == MfaMethod.recovery) "recovery" else "totp",
            code = code,
            rememberDevice = if (rememberDevice) true else null,
        )
        signIn(APIRequest.post<NativeLoginResponse, _>("/api/auth/mfa/verify", body, maxRetries = 0, failFast = true))
    }

    @Serializable
    private data class ExchangeBody(val code: String, val codeVerifier: String)

    /** The one-time code of `healthlog://oidc-callback` for a session. */
    suspend fun oidcNativeTokenExchange(code: String, codeVerifier: String): AuthSession =
        exchange("/api/auth/oidc/native/token", code, codeVerifier)

    private suspend fun exchange(path: String, code: String, codeVerifier: String): AuthSession = withContext(isolation) {
        signIn(
            APIRequest<NativeLoginResponse>(
                method = HTTPMethod.post,
                path = path,
                body = encodeJSON(ExchangeBody(code, codeVerifier)),
                extraHeaders = mapOf("X-Client-Type" to "native"),
                maxRetries = 0,
                failFast = true,
            ),
        )
    }

    /** The issuer is read before the request leaves: the tokens belong to that server. */
    private suspend fun signIn(req: APIRequest<NativeLoginResponse>): AuthSession {
        val issuer = credentialIssuer()
        val session = api.send(req).asAuthSession()
        persist(session, issuedBy = issuer)
        return session
    }

    /** Registering answers without a token, so a sign-in follows at once. */
    suspend fun register(
        email: String,
        username: String,
        password: String,
        timezone: String = HLClock.deviceZone().id,
        inviteToken: String? = null,
        setupToken: String? = null,
    ): AuthSession {
        val body = RegisterRequestBody(email, username, password, timezone, inviteToken, setupToken)
        api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/auth/register", body, maxRetries = 0, failFast = true))
        return when (val outcome = login(email, password)) {
            is LoginOutcome.Session -> outcome.session
            // A new account cannot have a second factor yet.
            is LoginOutcome.MfaRequired -> throw HLError.Unknown(localized("auth.error.incompleteResponse"))
        }
    }

    /** Assumed open when the question fails; the registration itself then says why not. */
    suspend fun registrationEnabled(): Boolean = registrationStatus().registrationEnabled

    @Serializable
    private data class OidcStatusResponse(val enabled: Boolean, val buttonLabel: String? = null, val only: Boolean)

    suspend fun oidcStatus(): OidcStatus {
        val req = APIRequest<OidcStatusResponse>(method = HTTPMethod.get, path = "/api/auth/oidc/status", maxRetries = 0, failFast = true)
        val resp = tryOrNull { api.send(req) } ?: return OidcStatus.unknown
        return OidcStatus(resp.enabled, resp.buttonLabel, resp.only)
    }

    /** The device forgets the session first and tells the server afterwards, so a sign-out never hangs on the network. */
    suspend fun logout() {
        deleteOwnDeviceRow()
        val previousUserID = withContext(isolation) {
            val revoke = revokeRequest(refreshToken = keychain.getString(KeychainKey.refreshToken))
            val previousUserID = wipeSessionCredentials()
            revokeTask = tasks.launch { tryOrNull { api.sendVoid(revoke) } }
            previousUserID
        }
        onLogoutCleanup?.invoke(previousUserID)
    }

    /** Runs after the Keychain is empty, with the account that was there. */
    suspend fun setOnLogoutCleanup(cleanup: (suspend (String?) -> Unit)?) = withContext(isolation) { onLogoutCleanup = cleanup }

    internal var onLogoutCleanup: (suspend (String?) -> Unit)? = null
        private set

    /** The message of the last sign-out to the server. The next sign-in waits for it. */
    var revokeTask: Job? = null
        private set

    // MARK: - Refresh

    @Serializable
    private data class RefreshBody(val refreshToken: String)

    @Serializable
    private data class RevokeBody(val refreshToken: String, val revoke: Boolean)

    suspend fun refresh(): RefreshOutcome = withContext(isolation) {
        val refreshToken = keychain.getString(KeychainKey.refreshToken) ?: return@withContext RefreshOutcome.transient
        val capturedPersistenceGeneration = credentialPersistenceGeneration
        // Never repeated: the token is good once.
        val deviceID = deviceIDForRefresh() ?: return@withContext RefreshOutcome.transient
        val req = refreshRequest(body = encodeJSON(RefreshBody(refreshToken)), deviceID = deviceID)
        leasedRefresh(req, sentRefreshToken = refreshToken, generation = capturedPersistenceGeneration)
    }

    /** The call, what its answer means and the writing of the new pair, with nothing in between. Runs inside of [leasedRefresh]. */
    internal suspend fun sendRefresh(
        req: APIRequest<NativeLoginResponse>,
        sentRefreshToken: String,
        generation: Long,
    ): RefreshOutcome = withContext(isolation) {
        try {
            val issuer = credentialIssuer()
            val session = api.send(req).asAuthSession()
            if (generation != credentialPersistenceGeneration) {
                HLLog.auth.notice("Refresh response discarded after account-boundary invalidation.")
                return@withContext RefreshOutcome.transient
            }
            persist(session, issuedBy = issuer, isRotation = true)
            RefreshOutcome.refreshed
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val outcome = if (RefreshOutcome.isSuperseded(error)) {
                adoptWinnerOfRefreshRace(sentRefreshToken = sentRefreshToken, generation = generation)
            } else {
                RefreshOutcome.classify(error)
            }
            HLLog.auth.warning("Refresh failed: ${outcome.name}, reason ${RefreshRefusalReason.of(error).name}")
            outcome
        }
    }

    // MARK: - Persistence

    /** All values of a session or none: what was stored comes back when one of them cannot be written. */
    private fun persist(session: AuthSession, issuedBy: URL?, isRotation: Boolean = false) {
        val pendingWrites = mutableListOf(KeychainKey.authToken to session.token)
        // The origin travels with the tokens.
        CredentialHostBinding.fingerprint(of = issuedBy)?.let { pendingWrites += KeychainKey.credentialHostFingerprint to it }
        session.refreshToken?.let { pendingWrites += KeychainKey.refreshToken to it }
        session.expiresAt?.let { pendingWrites += KeychainKey.accessTokenExpiresAt to iso8601(it) }
        // Read before the write below.
        pendingWrites += stalledExpiryWrites(session, isRotation)
        session.refreshTokenExpiresAt?.let { pendingWrites += KeychainKey.refreshTokenExpiresAt to iso8601(it) }
        // A refresh answers without a user. That must not empty the stored id.
        session.user.id.trimmedNonEmptyHint?.let { pendingWrites += KeychainKey.userID to it }
        identityHint(session.user)?.let { pendingWrites += KeychainKey.userDisplayName to it }
        val snapshot = pendingWrites.associate { (key, _) -> key to keychain.getString(key) }
        val writtenKeys = mutableListOf<String>()
        try {
            for ((key, value) in pendingWrites) {
                keychain.setString(value, key)
                writtenKeys += key
            }
        } catch (error: Exception) {
            for (key in writtenKeys) {
                val previous = snapshot[key]
                tryOrNull { if (previous != null) keychain.setString(previous, key) else keychain.remove(key) }
            }
            HLLog.auth.error("Keychain-persist partial failure, rolled back.")
            throw error
        }
        removeStalledExpiryMarker(unlessWrittenIn = pendingWrites)
    }

    /** The end the server says. An older one does not: there a rotation that hands back the expiry it replaced tells it. */
    private fun stalledExpiryWrites(session: AuthSession, isRotation: Boolean): List<Pair<String, String>> {
        session.sessionEndsAt?.let { return listOf(KeychainKey.refreshTokenExpiryStalled to iso8601(it)) }
        val next = session.refreshTokenExpiresAt ?: return emptyList()
        if (!isRotation || !expiryStalled(previous = keychain.getString(KeychainKey.refreshTokenExpiresAt), next = next)) return emptyList()
        return listOf(KeychainKey.refreshTokenExpiryStalled to iso8601(next))
    }

    private fun removeStalledExpiryMarker(unlessWrittenIn: List<Pair<String, String>>) {
        if (unlessWrittenIn.any { it.first == KeychainKey.refreshTokenExpiryStalled }) return
        tryOrNull { keychain.remove(KeychainKey.refreshTokenExpiryStalled) }
    }

    /** The pair a change of the password brought. It ended every other one. */
    suspend fun adoptRotatedSession(session: AuthSession) = withContext(isolation) {
        if (tryOrNull { persist(session, issuedBy = credentialIssuer()) } == null) HLLog.auth.error("Password change: new token pair not stored.")
    }

    // MARK: - Atomic credential teardown

    /**
     * Ends the session in the Keychain without a suspension in between, so a
     * waiting refresh cannot see half of it. Answers the account that was there.
     */
    suspend fun invalidateAndWipeSessionCredentials(): String? = withContext(isolation) { wipeSessionCredentials() }

    /** Everything of the deleted account that lies in the Keychain, in one turn. */
    internal suspend fun invalidateAndWipeDeletedAccountCredentials() = withContext(isolation) {
        credentialPersistenceGeneration += 1
        wipeDeletedAccountKeychain(using = keychain)
    }

    private fun wipeSessionCredentials(): String? {
        val previousUserID = keychain.getString(KeychainKey.userID)
        if (previousUserID != null) tryOrNull { keychain.setString(previousUserID, KeychainKey.lastSessionUserID) }
        credentialPersistenceGeneration += 1
        var firstError: Exception? = null
        for (key in CredentialHostBinding.credentialKeys + KeychainKey.userID) {
            try {
                keychain.remove(key)
            } catch (error: Exception) {
                if (firstError == null) firstError = error
            }
        }
        tryOrNull { keychain.remove(KeychainKey.userDisplayName) }
        firstError?.let { throw it }
        return previousUserID
    }

    // MARK: - Web-handoff login

    /** The one-time code of `healthlog://login-callback` for a session. */
    suspend fun webLoginTokenExchange(code: String, codeVerifier: String): AuthSession = exchange("/api/auth/native/token", code, codeVerifier)

    /** Whether the button for the browser may be offered. In doubt, no. */
    suspend fun webLoginAvailable(): Boolean = webLoginRouteStatus().isAvailable

    suspend fun webLoginRouteStatus(): WebLoginRouteStatus = withContext(isolation) {
        val host = AppEnvironment.currentBaseURL(keychain)?.hostName?.lowercase()
        cachedWebLoginRouteStatus?.let { if (it.first == host) return@withContext it.second }
        val status = resolveWebLoginRouteStatus()
        cachedWebLoginRouteStatus = host to status
        HLLog.auth.debug("Web-login route probe: ${status.logLabel}")
        status
    }

    private suspend fun resolveWebLoginRouteStatus(): WebLoginRouteStatus {
        val info = tryOrNull { api.fetchServerVersion() } ?: return WebLoginRouteStatus.Unreachable
        if (!WebHandoffLogin.isAvailable(on = info)) return WebLoginRouteStatus.VersionTooOld
        // A challenge to throw away. The real one is made when the browser opens.
        return api.probeWebLoginRoute(codeChallenge = OidcPKCE.generate().codeChallenge)
    }

    companion object {
        internal const val refreshPath = "/api/auth/refresh"

        /** `{ refreshToken, revoke: true }`, or the older route when there is no refresh token. Tried once. */
        internal fun revokeRequest(refreshToken: String?): APIRequest<EmptyPayload> {
            return APIRequest<EmptyPayload>(
                method = HTTPMethod.post,
                path = if (refreshToken == null) "/api/auth/logout" else refreshPath,
                body = refreshToken?.let { encodeJSON(RevokeBody(it, revoke = true)) },
                maxRetries = 0,
                failFast = true,
                allowsAuthenticationRecovery = false,
            )
        }

        /** Whole seconds: the wire has milliseconds, the stored text does not. */
        internal fun expiryStalled(previous: String?, next: Instant): Boolean {
            val before = previous?.let(::iso8601WithFractional) ?: return false
            return next.timeIntervalSince(before) < 1
        }

        /** When the session ends for good, once that is less than two weeks away. An end before the expiry is left from an earlier pair. */
        fun sessionEndingSoon(keychain: KeychainStoring, now: Instant = HLClock.now()): Instant? {
            val stored = keychain.getString(KeychainKey.refreshTokenExpiresAt) ?: return null
            val expiry = iso8601WithFractional(stored) ?: return null
            val end = keychain.getString(KeychainKey.refreshTokenExpiryStalled)?.let(::iso8601WithFractional) ?: return null
            return end.takeIf { it >= expiry && it > now && it.timeIntervalSince(now) <= sessionEndNoticeLead }
        }

        /** Fourteen days, in seconds. */
        internal const val sessionEndNoticeLead = 14.0 * 24 * 60 * 60

        /** The best name there is: display name, user name, the front of the address. */
        internal fun identityHint(user: User): String? = user.displayName?.trimmedNonEmptyHint
            ?: user.username?.trimmedNonEmptyHint
            ?: user.email?.trimmedNonEmptyHint?.substringBefore('@')?.trimmedNonEmptyHint
    }
}

// omitted: passkeyLogin, mfaWebauthnVerify: a passkey needs a build that the domain of the server names; the browser signs in with one
// omitted: rotatedSessionAdopter: a method reference does it
// omitted: withTimeout: the time limit of the passkey sign-in
