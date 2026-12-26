package dev.healthlog.android.services

import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.models.APIEnvelopeMeta
import dev.healthlog.android.models.APIRefusal
import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.models.APIValidationBounds
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.AccountAccessSections
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.DeclaredNewNames
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.MedicationPhaseConfigRefusal
import dev.healthlog.android.models.ProfileWriteRefusal
import dev.healthlog.android.models.User
import dev.healthlog.android.models.documents.DocumentRouteAccess
import dev.healthlog.android.models.documents.allowsGuardian
import dev.healthlog.android.models.documents.isGuardianOfManagedProfile
import dev.healthlog.android.repositories.APIConditionalReading
import dev.healthlog.android.repositories.ConditionalAnswer
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.readConditionally
import dev.healthlog.android.util.APIRetryClock
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.EndpointFailureDiagnostics
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.RateLimitDelay
import dev.healthlog.android.util.RecentFailureLog
import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.url
import dev.healthlog.android.util.withQueryItems
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** The server withdrew the grant to a record, or the session of the record changed. */
data class SharingRecoveryEvent(val reason: Reason, val reconciledUser: User?) {
    enum class Reason { accessDenied, sessionChanged }
}

/**
 * The one way to the server: headers, envelope, retries, the refresh after a
 * 401, and what each refusal means. An actor in Swift.
 */
class APIClient(
    environment: AppEnvironment,
    val keychain: KeychainStoring,
    val pinner: CertificatePinner = CertificatePinner(),
    httpClient: OkHttpClient = OkHttpClient(),
    /** Tells the patient session when there is a network. Null: it never waits. */
    isOnline: Flow<Boolean>? = null,
    internal val onUnauthorized: (suspend () -> Unit)? = null,
    private var refreshHandler: (suspend () -> RefreshOutcome)? = null,
    internal val failureLog: RecentFailureLog = RecentFailureLog.shared,
    private val retryClock: APIRetryClock = APIRetryClock.live,
    /** The areas that are off. Every request is held against them before it goes out. */
    val moduleRoutes: ModuleRouteGate = ModuleRouteGate(),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : APIClientProtocol,
    APIConditionalReading {
    internal val isolation = dispatcher.limitedParallelism(1)
    internal val tasks = CoroutineScope(SupervisorJob() + isolation)

    /** Shared by every request of this client. */
    internal val bulkGate = BulkUploadGate()

    @Volatile
    var environment: AppEnvironment = environment
        private set

    private val base = httpClient.newBuilder().certificatePinner(pinner.okHttpPinner()).build()

    /** For everything that may wait: up to a minute, also for a network. */
    internal val session = URLSession(base, URLSessionConfiguration(20.0, 60.0, waitsForConnectivity = true), isOnline)

    /** For a sign-in someone waits for. */
    internal val authSession = URLSession(base, URLSessionConfiguration(15.0, 20.0, waitsForConnectivity = false), isOnline = null)

    /** For an answer that comes piece by piece: two minutes without a word, ten in all. */
    internal val streamingSession = URLSession(base, URLSessionConfiguration(120.0, 600.0, waitsForConnectivity = false), isOnline = null)

    private var onAIRefusal: (suspend (AIRefusal) -> Unit)? = null
    private var onModuleDisabled: (suspend (String) -> Unit)? = null
    internal val mfaEnrollmentHold = MfaEnrollmentHoldState()
    private var selectedAccount: AccountAccessEntry? = null
    internal val authMeSnapshot = AuthMeSnapshot()
    internal val sharedReadFlights = SharedReadFlights()

    @Volatile
    private var sharingRecoveryHandler: (suspend (SharingRecoveryEvent) -> Unit)? = null

    // MARK: - Public API

    override suspend fun <T : Any> send(request: APIRequest<T>): T = withContext(isolation) {
        diagnosing(request) {
            val (data, response) = executeSharingAuthMe(request)
            readAnswer(to = request, data, response)
        }
    }

    /**
     * Status, decoding and the note of a failure of one answer. It is decoded
     * beside the lane of the client: every answer of an opening page used to be
     * read one after the other, and a small one waited for the long list in front of it.
     */
    internal suspend fun <T : Any> readAnswer(to: APIRequest<T>, data: ByteArray, response: HTTPURLResponse): T {
        recordingFailure(to.method, to.path, response, data) { ensureSuccess(response, data, to.method) }
        return withContext(Dispatchers.Default) {
            recordingFailure(to.method, to.path, response, data) { decodePayload(to, data, status = response.statusCode) }
        }
    }

    internal suspend fun <R> diagnosing(request: APIRequest<*>, operation: suspend () -> R): R {
        val started = TimeSource.Monotonic.markNow()
        try {
            return operation()
        } catch (error: Exception) {
            EndpointFailureDiagnostics.record(error, request.method, request.path, elapsedMs = started.elapsedNow().inWholeMilliseconds)
            throw error
        }
    }

    /** Notes a failure with the request id of exactly this answer. */
    internal fun <R> recordingFailure(method: HTTPMethod, path: String, response: HTTPURLResponse, data: ByteArray, check: () -> R): R = try {
        check()
    } catch (error: Exception) {
        failureLog.record(error, method, path, response, body = data)
        throw error
    }

    internal fun <T : Any> decodePayload(request: APIRequest<T>, data: ByteArray, status: Int): T {
        val text = data.decodeToString()
        val envelope = tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(request.response), text) }
        if (envelope != null) {
            val error = envelope.error
            if (error != null) throw HLError.Server(status, envelope.meta?.errorCode ?: envelope.errorCode, error)
            envelope.data?.let { return it }
        }
        return try {
            hlJson.decodeFromString(request.response, text)
        } catch (error: Exception) {
            // A 2xx without a body is the confirmation.
            if (data.isEmpty() && request.response == EmptyResponse.serializer()) {
                @Suppress("UNCHECKED_CAST")
                return EmptyResponse() as T
            }
            throw HLError.Decoding(error.toString())
        }
    }

    override suspend fun sendVoid(request: APIRequest<EmptyPayload>): Unit = withContext(isolation) {
        diagnosing(request) {
            val (data, response) = executeSharingAuthMe(request)
            recordingFailure(request.method, request.path, response, data) { ensureSuccess(response, data, request.method) }
        }
    }

    override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = withContext(isolation) {
        diagnosing(request) {
            val (data, response) = executeSharingAuthMe(request)
            recordingFailure(request.method, request.path, response, data) { ensureSuccess(response, data, request.method) }
            data to response
        }
    }

    override suspend fun streamLines(request: APIRequest<ByteArray>): Flow<String> = withContext(isolation) { openLines(request) }

    override suspend fun probeWebLoginRoute(codeChallenge: String): WebLoginRouteStatus = probeWebLogin(codeChallenge)

    override suspend fun <T : Any> conditionalRead(request: APIRequest<T>): ConditionalAnswer<T> = readConditionally(request)

    /** Part of the sign-out. The sessions store nothing; what is left are the answers held in memory. */
    override suspend fun purgeCachedResponses() = withContext(isolation) {
        invalidateAuthMeSnapshot()
        // The request ids belong to the session that ends.
        failureLog.clear()
    }

    override suspend fun cancelSharedReads() = withContext(isolation) { sharedReadFlights.cancelAll() }

    // MARK: - Internals

    suspend fun setRefreshHandler(handler: suspend () -> RefreshOutcome) = withContext(isolation) { refreshHandler = handler }

    suspend fun setAIRefusalHandler(handler: suspend (AIRefusal) -> Unit) = withContext(isolation) { onAIRefusal = handler }

    /** A module the server calls off goes in the same moment, without reading the account again. */
    suspend fun setModuleDisabledHandler(handler: suspend (String) -> Unit) = withContext(isolation) { onModuleDisabled = handler }

    /** Only an entry the server itself resolved. Anything unclear selects nothing. */
    suspend fun selectAccount(account: AccountAccessEntry?) = withContext(isolation) {
        selectedAccount = account?.takeIf {
            it.accountId.isNotEmpty() && it.level != AccountAccessLevel.unknown && it.recordKind != AccountRecordKind.unknown &&
                it.sections != AccountAccessSections.Unavailable
        }
    }

    suspend fun selectedAccountID(): String? = withContext(isolation) { selectedAccount?.accountId }

    fun setSharingRecoveryHandler(handler: suspend (SharingRecoveryEvent) -> Unit) {
        sharingRecoveryHandler = handler
    }

    /**
     * Another address, during the first setup. Refused while someone is signed
     * in and the address is another one: the tokens belong to the old one.
     */
    suspend fun setEnvironment(newEnvironment: AppEnvironment) = withContext(isolation) {
        val isInitialConfiguration = environment.baseURL == null
        val isSameAddress = environment.baseURL == newEnvironment.baseURL ||
            CredentialHostBinding.origin(of = environment.baseURL) == CredentialHostBinding.origin(of = newEnvironment.baseURL)
        if (!isInitialConfiguration && !isSameAddress && keychain.getString(KeychainKey.authToken) != null) {
            HLLog.security.error("setEnvironment refused: signed in to another address.")
            return@withContext
        }
        environment = newEnvironment
    }

    internal suspend fun execute(request: APIRequest<*>): Pair<ByteArray, HTTPURLResponse> {
        // Nothing goes out that the server refuses until the account has a second factor, and nothing for an area that is off.
        refuseBeforeSending(request.path, request.method, request.body)
        var urlRequest = buildURLRequest(request)
        var attempt = 0
        val maxRetries = request.maxRetries
        val budget = UnauthorizedBudget(userID = keychain.getString(KeychainKey.userID))
        var attemptedSharingReconcile = false
        val transport = if (request.failFast) authSession else session
        val gatesBulk = BulkUploadGate.covers(request.method, request.path)
        val isWrite = request.method != HTTPMethod.get
        // Only a write with a body waits a limited time for a network: it goes to the queue of its caller.
        val connectivityGrace = if (isQueueableWrite(request) && request.body != null) writeGrace else null
        // An attempt that went out and was never answered. Whatever the ones after it met, the server may have the write.
        var mayHaveLanded: HLError? = null
        while (true) {
            attempt += 1
            try {
                val (data, http) = bulkGated(gatesBulk) { transport.data(urlRequest, connectivityGrace) }
                if (http.statusCode == 401) {
                    // A proxy's 401, a wrong code, a wrong password: none of
                    // them speaks about the session. They reach the caller.
                    if (HLError.isFromElsewhere(401, body = data) || surfaces401(request.path, body = data)) return data to http
                    urlRequest = retryAfterUnauthorized(request, urlRequest, budget, refusal = data)
                        ?: throw if (isMfaEnrollmentHeldNow()) HLError.MfaEnrollmentRequired else HLError.Unauthorized
                    attempt = 0
                    continue
                }
                if (http.statusCode == 403 || http.statusCode == 409) {
                    val sharingCode = sharingErrorCode(data)
                    if (http.statusCode == 403 && sharingCode == "sharing.access.denied" && selectedAccount != null) {
                        recoverSharingContext(SharingRecoveryEvent.Reason.accessDenied, clearSelection = true)
                        return data to http
                    }
                    if (http.statusCode == 409 && sharingCode == "sharing.session.changed" && selectedAccount != null && !attemptedSharingReconcile) {
                        attemptedSharingReconcile = true
                        val selectedID = selectedAccount?.accountId
                        recoverSharingContext(SharingRecoveryEvent.Reason.sessionChanged, clearSelection = false)
                        if (selectedAccount?.accountId != selectedID) return data to http
                        urlRequest = buildURLRequest(request)
                        attempt = 0
                        continue
                    }
                }
                if (http.statusCode == 429) {
                    throw HLError.RateLimited(retryAfter = RateLimitDelay.seconds(from = http, body = data, now = retryClock.now()))
                }
                // A server whose key does not fit its data will not heal between two attempts.
                if (http.statusCode in 500..599 && attempt <= maxRetries && !isKeyMismatch(http, data)) {
                    retryClock.sleep(backoffDelay(attempt))
                    continue
                }
                return data to http
            } catch (urlError: URLError) {
                val mapped = mapURLError(urlError, sending = request)
                if (isWrite && (mapped == HLError.Network(HLError.Underlying.Timeout) || mapped == HLError.Network(HLError.Underlying.ConnectionLost))) {
                    mayHaveLanded = mapped
                }
                // Without a connection a write goes to the queue at once instead of waiting a minute for each attempt.
                val waitsInTheQueue = isWrite && mapped == HLError.Offline
                if (mapped.isRetriable && attempt <= maxRetries && !waitsInTheQueue) {
                    retryClock.sleep(backoffDelay(attempt))
                    continue
                }
                throw if (mapped.isRetriable) mayHaveLanded ?: mapped else mapped
            } catch (error: HLError) {
                if (error.isRetriable && attempt <= maxRetries) {
                    retryClock.sleep(rateLimitOrBackoffDelay(error, attempt))
                    continue
                }
                throw error
            }
        }
    }

    /** The place is held for the attempt alone. A wait before the next one keeps nobody out. */
    private suspend fun <R> bulkGated(gated: Boolean, attempt: suspend () -> R): R {
        if (!gated) return attempt()
        bulkGate.acquire()
        try {
            return attempt()
        } finally {
            bulkGate.release()
        }
    }

    private fun isKeyMismatch(http: HTTPURLResponse, data: ByteArray): Boolean =
        http.statusCode == 503 && sharingErrorCode(data) == HLError.encryptionKeyMismatchCode

    private fun envelope(data: ByteArray): APIEnvelope<EmptyPayload>? =
        tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(EmptyPayload.serializer()), data.decodeToString()) }

    private fun sharingErrorCode(data: ByteArray): String? = envelope(data)?.let { it.meta?.errorCode ?: it.errorCode }

    private suspend fun recoverSharingContext(reason: SharingRecoveryEvent.Reason, clearSelection: Boolean) {
        if (clearSelection) selectedAccount = null
        purgeCachedResponses()
        val user = tryOrNull { send(APIRequest.get<User>("/api/auth/me")) }
        sharingRecoveryHandler?.invoke(SharingRecoveryEvent(reason, reconciledUser = user))
    }

    /** What one request may still spend after a 401: one refresh, and one try with a bearer that changed meanwhile. */
    internal class UnauthorizedBudget(
        /** The account when the request was first built. A new bearer counts only for the same one. */
        val userID: String?,
    ) {
        var attemptedRefresh = false
        var retriedAfterRotation = false
    }

    /** The request to send again, or null to give up. */
    internal suspend fun retryAfterUnauthorized(
        request: APIRequest<*>,
        urlRequest: URLRequest,
        budget: UnauthorizedBudget,
        refusal: ByteArray,
    ): URLRequest? {
        // Someone else signed in meanwhile. This 401 answers the old bearer:
        // the body must not go to the new account, and the new session is fine.
        if (RequestOwnerBinding.canonical(keychain.getString(KeychainKey.userID)) != RequestOwnerBinding.canonical(budget.userID) &&
            !isAuthExempt(request.path)
        ) {
            HLLog.api.info("401 for a session that has since changed accounts, not re-sent")
            return null
        }
        val currentBearer = keychain.getString(KeychainKey.authToken)?.let { "Bearer $it" }
        if (!budget.retriedAfterRotation && request.allowsAuthenticationRecovery && !isAuthExempt(request.path) &&
            urlRequest.value(forHTTPHeaderField = "Authorization") != currentBearer
        ) {
            budget.retriedAfterRotation = true
            HLLog.api.info("401 with a superseded bearer, retrying with the rotated session")
            return buildURLRequest(request)
        }
        if (!shouldRetryAfterUnauthorized(request, budget, refusal)) return null
        return buildURLRequest(request)
    }

    private suspend fun shouldRetryAfterUnauthorized(request: APIRequest<*>, budget: UnauthorizedBudget, refusal: ByteArray): Boolean =
        request.allowsAuthenticationRecovery && handleUnauthorizedAndShouldRetry(request, budget, refusal)

    /**
     * At most one refresh, and only the verdict it brings ends the session. A route that says 401 to a bearer just
     * renewed fails alone, as does one that takes part in the sign-in. A session that has nothing to renew itself with ends
     * on the word about its bearer.
     */
    private suspend fun handleUnauthorizedAndShouldRetry(request: APIRequest<*>, budget: UnauthorizedBudget, refusal: ByteArray): Boolean {
        HLLog.api.warning("401 Unauthorized")
        val refreshHandler = refreshHandler
        if (budget.attemptedRefresh || isAuthExempt(request.path) || refreshHandler == null) return false
        budget.attemptedRefresh = true
        val outcome = refreshHandler()
        if (!outcome.shouldLogout && (outcome.didRefresh || !isUnrenewable(refusal))) return outcome.didRefresh
        // Only set going, never waited for. The sign-out stops every request under way, this one too: waited for here,
        // it stopped itself half way, and the app stayed signed in with a session nobody accepts. iOS 1.7 waits.
        onUnauthorized?.let { ended -> tasks.launch { ended() } }
        return false
    }

    /** Every request would fail from now on: the server refuses the bearer in its own words, and there is no refresh token. */
    private fun isUnrenewable(refusal: ByteArray): Boolean =
        keychain.getString(KeychainKey.authToken) != null && keychain.getString(KeychainKey.refreshToken) == null &&
            !HLError.isFromElsewhere(401, body = refusal) && errorCode(refusal) in sessionRefusalCodes

    /** Waits as long as the server says, plus a little. Longer than a minute is for the caller to decide. */
    private fun rateLimitOrBackoffDelay(error: HLError, attempt: Int): Long {
        val retryAfter = (error as? HLError.RateLimited)?.retryAfter
        if (retryAfter != null && retryAfter > 0) {
            if (retryAfter > inRequestRateLimitCeiling) throw error
            return ((retryAfter + Random.nextDouble(0.0, 0.5)) * 1_000_000_000).toLong()
        }
        return backoffDelay(attempt)
    }

    /** `httpAdditionalHeaders` of the session. */
    internal fun applySessionHeaders(to: URLRequest) {
        to.setValue("$userAgentProduct/${environment.appVersion} (${environment.bundleID})", forHTTPHeaderField = "User-Agent")
        // Asks the sign-in for a bearer instead of a cookie.
        to.setValue("native", forHTTPHeaderField = "X-Client-Type")
    }

    internal suspend fun buildURLRequest(request: APIRequest<*>): URLRequest {
        val configuredBaseURL = environment.baseURL ?: throw HLError.ServerNotConfigured
        // The path is complete and encoded. The address may end in a slash.
        val joined = url(configuredBaseURL.absoluteString.substringBefore('?').removeSuffix("/") + request.path)
            ?: throw HLError.Unknown("Could not build URL for ${request.path}")
        val finalURL = if (request.query.isEmpty()) joined else joined.withQueryItems(request.query)
        val req = URLRequest(finalURL)
        req.httpMethod = request.method.rawValue
        req.isOneShot = request.onlyOnce
        applySessionHeaders(to = req)
        req.setValue("application/json", forHTTPHeaderField = "Accept")
        req.setValue(AppLanguage.current.acceptLanguageHeader, forHTTPHeaderField = "Accept-Language")
        DeclaredNewNames.declare(on = req, method = request.method)
        request.body?.let {
            req.httpBody = it
            req.setValue("application/json", forHTTPHeaderField = "Content-Type")
        }
        // Asked here, beside the bearer, and again whenever the request is rebuilt.
        val owner = currentCoroutineContext()[RequestOwnerBinding]?.owner
        if (!RequestOwnerBinding.admits(owner, signedIn = keychain.getString(KeychainKey.userID))) throw HLError.authenticatedSessionChanged
        val credentialsAdmitted = admitsStoredCredentials(to = finalURL, path = request.path)
        if (credentialsAdmitted) {
            keychain.getString(KeychainKey.authToken)?.let { req.setValue("Bearer $it", forHTTPHeaderField = "Authorization") }
        }
        tryOrNull { keychain.deviceID() }?.let { req.setValue(it, forHTTPHeaderField = "X-Device-Id") }
        environment.applyAccessHeaders(to = req)
        // An empty key means that the route reads none.
        if (request.method.requiresIdempotency && request.idempotencyKey.headerValue.isNotEmpty()) {
            req.setValue(request.idempotencyKey.headerValue, forHTTPHeaderField = "Idempotency-Key")
        }
        for ((key, value) in request.extraHeaders) req.setValue(value, forHTTPHeaderField = key)
        if (!credentialsAdmitted) req.setValue(null, forHTTPHeaderField = "Authorization")
        applySelectedAccount(to = req, request = request)
        return req
    }

    private suspend fun applySelectedAccount(to: URLRequest, request: APIRequest<*>) {
        val header = "X-HealthLog-Account"
        if (request.extraHeaders.keys.any { it.equals(header, ignoreCase = true) }) {
            throw HLError.Server(403, "sharing.client.selector_not_centralized", "Account selector must be applied by APIClient")
        }
        val meant = currentCoroutineContext()[RequestRecordBinding]
        val selectedAccount = selectedAccount
        if (selectedAccount == null && meant == null) return
        val route = recordRoute(request.path, request.method)
        if (route == RecordRoute.Actor) return
        // Asked whenever the request is rebuilt, like the owner.
        if (meant != null && meant.record != selectedAccount?.accountId) throw HLError.authenticatedSessionChanged
        if (selectedAccount == null) return
        if (!route.admits(selectedAccount, request.method)) throw localSharingDenial()
        to.setValue(selectedAccount.accountId, forHTTPHeaderField = header)
    }

    /** Whose record a route is about, and what a grant to it needs. */
    sealed interface RecordRoute {
        /** The person themselves, whichever record is on the screen. */
        data object Actor : RecordRoute

        /** Only the guardian of a managed profile. */
        data class Guardian(val section: AccountAccessSection) : RecordRoute
        data object GuardianRecord : RecordRoute

        /** A grant to manage, for every method. */
        data class Manage(val section: AccountAccessSection) : RecordRoute
        data class Section(val section: AccountAccessSection) : RecordRoute
        data object WholeRecord : RecordRoute

        /** A POST that only reads. */
        data object WholeRecordQuery : RecordRoute

        /** Refused: a new route has to be put in its place first. */
        data object Unclassified : RecordRoute

        fun admits(account: AccountAccessEntry, method: HTTPMethod): Boolean = when (this) {
            is Actor -> true
            is Guardian -> account.allowsGuardian(section)
            is GuardianRecord -> account.isGuardianOfManagedProfile
            is Manage -> account.level == AccountAccessLevel.manage && account.allows(section, write = true)
            is Section -> account.allows(section, write = method != HTTPMethod.get)
            is WholeRecord -> account.allowsWholeRecord(write = method != HTTPMethod.get)
            is WholeRecordQuery -> account.allowsWholeRecord(write = false)
            is Unclassified -> false
        }
    }

    /** Throws what the answer means, unless it is a 2xx. The order matters: the more specific meaning first. */
    internal fun ensureSuccess(response: HTTPURLResponse, data: ByteArray, method: HTTPMethod = HTTPMethod.get) {
        if (response.statusCode in 200..299) return
        if (response.statusCode == 409 && reportsIdempotentReplayInFlight(response)) throw HLError.IdempotencyReplayInFlight
        if (HLError.isFromElsewhere(response.statusCode, body = data)) {
            // Whoever deletes takes a 404 for done. A proxy says nothing about the entry.
            val status = if (method == HTTPMethod.delete) 503 else response.statusCode
            throw HLError.Server(status, code = null, message = "HTTP ${response.statusCode}", fromElsewhere = true)
        }
        val envelope = envelope(data)
        val meta = envelope?.meta
        if (response.statusCode == 409 && isBatchConflictInFlight(response, code = meta?.errorCode ?: envelope?.errorCode)) {
            throw HLError.IdempotencyReplayInFlight
        }
        noteMfaEnrollmentRefusal(response.statusCode, errorCode = meta?.errorCode, url = response.url)
        val module = if (response.statusCode == 403) disabledModule(errorCode = meta?.errorCode, module = meta?.module) else null
        if (module != null) {
            onModuleDisabled?.let { handler -> Task { handler(module) } }
            // It may also name an AI capability; the page then says why.
            meta?.let { AIRefusal.moduleRefusal(it) }?.let { refusal -> onAIRefusal?.let { handler -> Task { handler(refusal) } } }
            throw HLError.ModuleDisabled(module)
        }
        AIRefusal.from(response.statusCode, meta, topLevelCode = envelope?.errorCode)?.let { refusal ->
            onAIRefusal?.let { handler -> Task { handler(refusal) } }
            throw HLError.AiUnavailable(refusal)
        }
        APIRefusal.throwIfReasoned(meta)
        val msg = envelope?.error ?: "HTTP ${response.statusCode}"
        val path = response.url?.path.orEmpty()
        // An occupied slot names the take that holds it.
        IntakeWriteRefusal.throwIfPinHeldByTake(status = response.statusCode, code = meta?.errorCode, body = data)
        // Two routes name each refused field of a 422.
        MedicationPhaseConfigRefusal.from(path, response.statusCode, body = data)?.let { throw it }
        ProfileWriteRefusal.from(path, response.statusCode, body = data)?.let { throw it }
        APIRefusalDetail.detail(path, response.statusCode, meta, message = msg)?.let { throw it }
        throw HLError.Server(
            status = response.statusCode,
            code = refusalCode(response.statusCode, meta, fallback = envelope?.errorCode),
            message = APIValidationBounds.message(response.statusCode, serverMessage = envelope?.error, body = data) ?: msg,
            reason = meta?.reason?.takeIf { response.statusCode == 401 },
        )
    }

    /** A quarter of a second, doubled each time, five seconds at most, a fifth more or less. Nanoseconds. */
    private fun backoffDelay(attempt: Int): Long {
        val exponential = min(5.0, 0.25 * 2.0.pow(attempt - 1))
        val jitter = Random.nextDouble(-0.2, 0.2) * exponential
        return (maxOf(0.05, exponential + jitter) * 1_000_000_000).toLong()
    }

    internal fun mapURLError(error: URLError): HLError = when (error.code) {
        URLError.Code.timedOut -> HLError.Network(HLError.Underlying.Timeout)
        URLError.Code.notConnectedToInternet -> HLError.Offline
        // Cut off on the way: a write may have reached the server.
        URLError.Code.networkConnectionLost -> HLError.Network(HLError.Underlying.ConnectionLost)
        URLError.Code.cannotFindHost -> HLError.Network(HLError.Underlying.DnsFailure)
        URLError.Code.secureConnectionFailed -> HLError.Network(HLError.Underlying.SslPinning)
        URLError.Code.cancelled -> HLError.Canceled
        URLError.Code.other -> HLError.Network(HLError.Underlying.Other(error.message.orEmpty()))
    }

    /** A write cut off while its task goes on was cancelled by nobody. It is not sent again by itself and not forgotten. */
    private suspend fun mapURLError(error: URLError, sending: APIRequest<*>): HLError {
        val mapped = mapURLError(error)
        if (!isQueueableWrite(sending)) return mapped
        // No server within reach, whatever the reason: a write that was never sent waits in the queue, at any age.
        if (!error.mayHaveLeftTheDevice && error.code != URLError.Code.secureConnectionFailed && error.code != URLError.Code.cancelled) return HLError.Offline
        val meant = mapped != HLError.Canceled || !currentCoroutineContext().isActive
        return if (meant) mapped else HLError.Network(HLError.Underlying.WriteCancelled)
    }

    /** Any write that is neither a step of the sign-in nor a stream. */
    private fun isQueueableWrite(request: APIRequest<*>): Boolean = request.method != HTTPMethod.get && !request.failFast && !request.streaming

    /** Only the extra headers change, signed in or not. */
    suspend fun setAccessHeaders(stored: List<ServerAccessHeader>) = withContext(isolation) {
        environment = environment.replacingStoredAccessHeaders(stored)
    }

    companion object {
        /** iOS sends `HealthLog-iOS`. The server tells the two apart in the list of sessions. */
        internal const val userAgentProduct = "HealthLog-Android"

        /** How long a write with a body waits for a network before it goes to the queue of its caller. Seconds. */
        internal const val writeGrace = 5.0

        /** The longest wait inside one request. */
        internal const val inRequestRateLimitCeiling = 60.0

        /** The way in is not itself refreshed: that would go round in circles. */
        private fun isAuthExempt(path: String): Boolean = listOf(
            "/api/auth/login", "/api/auth/refresh", "/api/auth/logout", "/api/auth/passkey/", "/api/auth/register",
            // The ticket or the code is the credential here, there is no bearer yet.
            "/api/auth/mfa", "/api/auth/oidc",
        ).any { path.startsWith(it) }

        /** Here a 401 speaks about what was sent, and reaches the caller as it is. */
        internal fun preserves401Body(path: String): Boolean =
            path == AuthService.refreshPath ||
            path.startsWith("/api/auth/mfa/verify") ||
                path == "/api/auth/passkey/login-verify" ||
                path == "/api/settings/account" ||
                path == "/api/settings/data" ||
                path.startsWith("/api/auth/step-up") ||
                path.startsWith("/api/auth/me/mfa")

        const val recordSearchPath = "/api/search"

        internal fun recordRoute(path: String, method: HTTPMethod = HTTPMethod.get): RecordRoute {
            fun under(prefix: String) = path == prefix || path.startsWith("$prefix/")
            val actorPrefixes = listOf(
                "/api/auth", "/api/account", "/api/meta", "/api/health", "/api/version",
                "/api/devices", "/api/notifications", "/api/integrations", "/api/import",
                "/api/workouts", "/api/insights/ecg", "/api/settings/module-list-layout",
            )
            if (actorPrefixes.any(::under)) return RecordRoute.Actor
            // The device of the owner writes its own record.
            if (path == "/api/symptoms/events/batch" || path.endsWith("/by-external-ids")) return RecordRoute.Actor
            if (path in emergencyCardActorPaths) return RecordRoute.Actor
            guardedRecordRoute(path, method)?.let { return it }
            val sections = listOf(
                "/api/measurements" to AccountAccessSection.measurements,
                "/api/custom-metrics" to AccountAccessSection.measurements,
                "/api/activity/calendar" to AccountAccessSection.measurements,
                "/api/medications" to AccountAccessSection.medications,
                "/api/biomarkers" to AccountAccessSection.labs,
                "/api/labs" to AccountAccessSection.labs,
                "/api/allergies" to AccountAccessSection.profile,
                "/api/family-history" to AccountAccessSection.profile,
                "/api/anamnesis" to AccountAccessSection.profile,
                "/api/encounters" to AccountAccessSection.profile,
                "/api/vaccinations" to AccountAccessSection.profile,
                // The doctors a visit names.
                "/api/practitioners" to AccountAccessSection.profile,
                "/api/illness" to AccountAccessSection.illness,
                "/api/symptoms" to AccountAccessSection.illness,
                "/api/mood" to AccountAccessSection.mind,
                "/api/mental-health" to AccountAccessSection.mind,
                "/api/cycle" to AccountAccessSection.cycle,
                "/api/documents" to AccountAccessSection.documents,
            )
            sections.firstOrNull { under(it.first) }?.let { return RecordRoute.Section(it.second) }
            val wholeRecordPrefixes = listOf("/api/dashboard", "/api/insights", "/api/export/health-record", "/api/timeline")
            if (wholeRecordPrefixes.any(::under)) return RecordRoute.WholeRecord
            if (path == recordSearchPath && method == HTTPMethod.post) return RecordRoute.WholeRecordQuery
            return RecordRoute.Unclassified
        }

        /** About the one who asks, not about the record. */
        internal val emergencyCardActorPaths: Set<String> =
            setOf("/api/emergency-card/wallet/apple/relay-hint", "/api/emergency-card/wallet/apple/ready-push/dismiss")

        /** Routes whose need depends on the method or on the guardian. Null for every other. */
        private fun guardedRecordRoute(path: String, method: HTTPMethod): RecordRoute? {
            fun under(prefix: String) = path == prefix || path.startsWith("$prefix/")
            if (under("/api/record-settings") || under("/api/emergency-card") || under("/api/anamnesis/emergency")) return RecordRoute.GuardianRecord
            // The list of symptoms belongs to the owner of the record: a delegate picks from it, defining takes the right to manage.
            if (method != HTTPMethod.get && under("/api/symptoms/definitions")) return RecordRoute.Manage(AccountAccessSection.illness)
            when (DocumentRouteAccess.need(path, method)) {
                DocumentRouteAccess.Need.read -> return RecordRoute.Section(AccountAccessSection.documents)
                DocumentRouteAccess.Need.guardian -> return RecordRoute.Guardian(AccountAccessSection.documents)
                DocumentRouteAccess.Need.ownerOnly -> return RecordRoute.Unclassified
                null -> Unit
            }
            if (under("/api/imaging")) {
                val isSectionLevel = method == HTTPMethod.get || (method == HTTPMethod.post && path == "/api/imaging")
                return if (isSectionLevel) RecordRoute.Section(AccountAccessSection.labs) else RecordRoute.Manage(AccountAccessSection.labs)
            }
            if (!under("/api/seizures")) return null
            val isWriteLevelPost = method == HTTPMethod.post && isWriteLevelSeizurePost(path)
            return if (method == HTTPMethod.get || isWriteLevelPost) {
                RecordRoute.Section(AccountAccessSection.illness)
            } else {
                RecordRoute.Manage(AccountAccessSection.illness)
            }
        }

        /** Swift: `SeizureRoutePaths.isWriteLevelPost`. A new seizure and a rescue dose. */
        private fun isWriteLevelSeizurePost(path: String): Boolean {
            if (path == "/api/seizures/events") return true
            val parts = path.splitOmittingEmpty('/')
            return parts.size == 5 && parts[2] == "events" && parts[4] == "rescue"
        }

        private fun localSharingDenial(): HLError =
            HLError.Server(403, "sharing.client.access.denied", "Selected record does not admit this request")

        internal const val idempotentReplayHeader = "X-Idempotent-Replay"

        /** Missing or unreadable means no: another 409 keeps its own meaning. */
        internal fun reportsIdempotentReplayInFlight(response: HTTPURLResponse): Boolean =
            response.value(forHTTPHeaderField = idempotentReplayHeader)?.trimmingWhitespacesAndNewlines()?.lowercase() == "false"

        /** On the batch of readings the same also comes as a bare conflict without the header. Only one marked as a replay keeps its own meaning. */
        internal fun isBatchConflictInFlight(response: HTTPURLResponse, code: String?): Boolean {
            // `MeasurementBatchInvalid.routeSuffix`, a file of the sync.
            if (response.url?.path?.endsWith("/api/measurements/batch") != true || code != null && code != "http.conflict") return false
            return response.value(forHTTPHeaderField = idempotentReplayHeader)?.trimmingWhitespacesAndNewlines()?.lowercase() != "true"
        }

        /** Swift: `HLError.refusalCode`. A `410` whose reason says that the entry is settled for good carries it in the code. */
        internal fun refusalCode(status: Int, meta: APIEnvelopeMeta?, fallback: String?): String? {
            val code = meta?.errorCode ?: fallback
            val reason = meta?.reason
            if (status != 410 || reason != HLError.deletedInHealthLogReason && reason != HLError.excludedFromSyncReason) return code
            return if (code != null && (code == reason || code.endsWith(".$reason"))) code else reason
        }
    }
}

// omitted: guarded: the demonstration keeps every request on the device; it has its own package
// omitted: uploadFile: sends a file from disk, which only the import of an Apple Health export does
// omitted: disableCookies, purgeStoredCookies: OkHttp keeps no cookies unless told to, and no earlier version did
// omitted: deletedInHealthLogReason, isDeletedInHealthLog, excludedFromSyncReason, isExcludedFromSync, isFinalSyncRefusal: with the other properties in HLError.kt
// omitted: batchGzip: packs the two batch routes of Apple Health; the health sync of this app has routes of its own
// inlined: throwIfIssuesRefusal: the two lines of ensureSuccess
