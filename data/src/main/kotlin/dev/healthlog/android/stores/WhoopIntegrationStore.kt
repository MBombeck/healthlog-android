package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.WhoopStatus
import dev.healthlog.android.models.WhoopTestResult
import dev.healthlog.android.repositories.WhoopRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.WhoopConnectOutcome
import dev.healthlog.android.services.WhoopConnecting
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.appendingPathComponent

/** WHOOP: the account brings its own developer app, then connects it. */
class WhoopIntegrationStore(
    private val repo: WhoopRepository,
    private val connector: WhoopConnecting? = null,
    private val baseURLProvider: () -> URL? = { null },
    private val authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry? = null,
    private val userIDProvider: () -> String? = { null },
) : LogoutClearable {
    enum class WhoopStage { loading, needsCredentials, needsConnect, tokenExpired, connected }

    var status: WhoopStatus? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastTestResult: WhoopTestResult? by mutableStateOf(null)
        private set

    /** Counts the sign-outs: an answer from before one belongs to nobody. */
    private var localGeneration = 0L

    private class EffectLease(val localGeneration: Long, val authenticated: AuthenticatedSessionLease?)

    val stage: WhoopStage
        get() {
            val status = status ?: return WhoopStage.loading
            return when {
                status.connected -> if (status.needsReconnect) WhoopStage.tokenExpired else WhoopStage.connected
                status.configured == true -> WhoopStage.needsConnect
                else -> WhoopStage.needsCredentials
            }
        }
    var lastErrorCode: String? by mutableStateOf(null)
        private set

    suspend fun loadStatus() {
        val lease = captureEffectLease() ?: return
        error = null
        reporting({ if (isCurrent(lease)) error = it }) {
            val loadedStatus = repo.status()
            if (!isCurrent(lease)) return@reporting
            status = loadedStatus
            if (loadedStatus.connected && !loadedStatus.needsReconnect) lastErrorCode = null
        }
    }

    /** One action: the lock of the page, then the request, then the state it left behind. */
    private suspend fun working(failed: (HLError) -> Unit = {}, reload: Boolean = true, request: suspend (stillCurrent: () -> Boolean) -> Unit) {
        val lease = captureEffectLease() ?: return
        isWorking = true
        error = null
        lastTestResult = null
        try {
            reporting({
                if (isCurrent(lease)) {
                    error = it
                    failed(it)
                }
            }) {
                request { isCurrent(lease) }
                if (reload && isCurrent(lease)) loadStatus()
            }
        } finally {
            if (isCurrent(lease)) isWorking = false
        }
    }

    suspend fun saveCredentials(clientId: String, clientSecret: String) = working { repo.saveCredentials(clientId, clientSecret) }

    suspend fun removeCredentials() = working { repo.deleteCredentials() }

    suspend fun syncNow(fullSync: Boolean = false) = working { repo.sync(fullSync) }

    val isRateLimitParked: Boolean
        get() = status?.health?.canResume == true || lastErrorCode == "rate_limited" || lastErrorCode == "rate_limited_self"

    suspend fun testConnection() = working(failed = { lastErrorCode = serverCode(from = it) }, reload = false) { stillCurrent ->
        val result = repo.test()
        if (stillCurrent()) {
            lastTestResult = result
            lastErrorCode = null
        }
    }

    suspend fun resume() = working(failed = { lastErrorCode = serverCode(from = it) }) { stillCurrent ->
        repo.resume()
        if (stillCurrent()) lastErrorCode = null
    }

    suspend fun disconnect() = working { repo.disconnect() }

    suspend fun connect() {
        val connector = connector ?: return
        val connectURL = connectURL ?: run {
            // Without an address there is no page to open, and the line of the page says so.
            error = HLError.ServerNotConfigured
            return
        }
        working(reload = false) { stillCurrent ->
            val outcome = connector.connect(connectURL = connectURL)
            if (!stillCurrent()) return@working
            // Whatever the browser said, the server knows how it ended.
            loadStatus()
            if (!stillCurrent() || outcome !is WhoopConnectOutcome.Failed) return@working
            outcome.userFacingMessage?.let { error = HLError.Server(status = 400, code = outcome.reason.ifEmpty { "connect" }, message = it) }
        }
    }

    /** On the server that is set now. */
    internal val connectURL: URL?
        get() = baseURLProvider()?.appendingPathComponent("/api/whoop/connect")

    override fun clearOnLogout() {
        localGeneration += 1
        status = null
        isWorking = false
        error = null
        lastTestResult = null
        lastErrorCode = null
    }

    private fun captureEffectLease(): EffectLease? {
        val registry = authenticatedSessionRegistry ?: return EffectLease(localGeneration, authenticated = null)
        val authenticated = userIDProvider()?.let { registry.capture(ownerID = it) } ?: return null
        return EffectLease(localGeneration, authenticated)
    }

    private fun isCurrent(lease: EffectLease): Boolean = lease.localGeneration == localGeneration && lease.authenticated?.ownsRegistryGeneration != false

    private companion object {
        fun serverCode(from: HLError): String? = (from as? HLError.Server)?.code
    }
}
