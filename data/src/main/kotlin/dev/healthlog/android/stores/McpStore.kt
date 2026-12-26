package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ApiTokenDTO
import dev.healthlog.android.models.ApiTokenMintResponse
import dev.healthlog.android.models.McpConnectionDTO
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.repositories.ApiTokenRepository
import dev.healthlog.android.repositories.McpRepository
import dev.healthlog.android.services.SecurityStepUp
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Runs [body] and gives back the sentence of a failure: the error's own, or [otherwise] for one nobody named. */
private suspend fun failure(otherwise: String, body: suspend () -> Unit): String? = try {
    body()
    null
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (error: HLError) {
    error.userFacingDescription
} catch (_: Exception) {
    localized(otherwise)
}

class McpStore(
    private val repo: McpRepository,
    private val proofUpFront: suspend () -> Boolean = { true },
    now: () -> Instant = HLClock::now,
) : LogoutClearable {
    var connections by mutableStateOf(emptyList<McpConnectionDTO>())
        private set
    var tokens by mutableStateOf(emptyList<ApiTokenDTO>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isMinting by mutableStateOf(false)
        private set
    var revoking by mutableStateOf(emptySet<String>())
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** The secret, until its sheet is closed. */
    var freshToken: ApiTokenMintResponse? by mutableStateOf(null)
        private set
    val stepUp = StepUpRetry(now)

    /** The account turned out to have no second factor: the next attempt goes without proof. */
    private var proofWaived = false

    fun waiveProof() {
        proofWaived = true
        stepUp.cancel()
        if (error == StepUpRetry.requiredMessage) error = null
    }

    val activeTokens: List<ApiTokenDTO>
        get() = tokens.filter { it.isLive() }
    val inactiveTokens: List<ApiTokenDTO>
        get() = tokens.filterNot { it.isLive() }

    /** Both lists at once. One that fails leaves the other as it came. */
    suspend fun load() {
        isLoading = true
        error = null
        try {
            coroutineScope {
                val conns = async { failure("Couldn't load MCP connections. Please try again.") { connections = repo.listConnections() } }
                val toks = async { failure("Couldn't load MCP tokens. Please try again.") { tokens = repo.listTokens() } }
                error = listOf(conns.await(), toks.await()).firstNotNullOfOrNull { it }
            }
        } finally {
            isLoading = false
        }
    }

    suspend fun revokeConnection(id: String) = revoking(id) {
        val previous = connections
        connections = connections.filterNot { it.id == id }
        error = failure("Couldn't revoke the connection. Please try again.") { repo.revokeConnection(id) }
        if (error != null) connections = previous
    }

    suspend fun revokeToken(id: String) = revoking(id) {
        error = failure("Couldn't revoke the token. Please try again.") {
            repo.revokeToken(id)
            tokens = tryOrNull { repo.listTokens() } ?: tokens
        }
    }

    private suspend fun revoking(id: String, body: suspend () -> Unit) {
        if (id in revoking) return
        revoking = revoking + id
        error = null
        try {
            body()
        } finally {
            revoking = revoking - id
        }
    }

    /** `true` when the token exists. Asks for the proof first where the server would refuse without one. */
    suspend fun mintToken(name: String, scope: McpTokenScope): Boolean {
        val trimmed = name.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty() || isMinting) return false
        isMinting = true
        error = null
        try {
            val elevation = stepUp.take()
            val waived = proofWaived
            proofWaived = false
            if (elevation == null && !waived && proofUpFront()) {
                stepUp.require()
                error = StepUpRetry.requiredMessage
                return false
            }
            freshToken = mintOnce(trimmed, scope, elevation)
            tokens = tryOrNull { repo.listTokens() } ?: tokens
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (err: HLError) {
            error = if (stepUp.requestIfProofRefusal(err)) {
                StepUpRetry.requiredMessage
            } else if (err.leavesOpenWhetherItArrived) {
                // Nobody has seen it. In the list it can be revoked.
                tokens = tryOrNull { repo.listTokensAtOnce() } ?: tokens
                localized("settings.mcp.error.maybeCreated")
            } else {
                err.userFacingDescription
            }
        } catch (_: Exception) {
            error = localized("Couldn't create the token. Please try again.")
        } finally {
            isMinting = false
        }
        return false
    }

    /** An account whose last factor went away meanwhile needs no proof, and is refused for bringing one. */
    private suspend fun mintOnce(name: String, scope: McpTokenScope, elevation: String?): ApiTokenMintResponse = try {
        repo.mintToken(name, scope, elevation)
    } catch (err: HLError) {
        if (elevation == null || !SecurityStepUp.isMfaNotEnrolled(err)) throw err
        repo.mintToken(name, scope, elevation = null)
    }

    /** The sheet went away before a token was made. */
    fun abandonMint() {
        stepUp.cancel()
        proofWaived = false
        if (error == StepUpRetry.requiredMessage) error = null
    }

    fun clearFreshToken() {
        freshToken = null
    }

    fun clearError() {
        error = null
    }

    override fun clearOnLogout() {
        connections = emptyList()
        tokens = emptyList()
        freshToken = null
        error = null
        revoking = emptySet()
        isLoading = false
        isMinting = false
        stepUp.cancel()
        proofWaived = false
    }

    companion object {
        /** In doubt yes: the server then says that none is needed. */
        fun accountNeedsProof(state: AccountSecurityStore.TwoFactorState): Boolean {
            val status = (state as? AccountSecurityStore.TwoFactorState.Loaded)?.status ?: return true
            if (status.totp.enabled || status.webauthn.isNotEmpty()) return true
            return status.proofMethods?.contains("passkey") ?: true
        }

        suspend fun resolveProofUpFront(security: AccountSecurityStore): Boolean {
            if (security.twoFactor !is AccountSecurityStore.TwoFactorState.Loaded) security.loadTwoFactor()
            return accountNeedsProof(security.twoFactor)
        }
    }
}

class ApiTokenStore(private val repo: ApiTokenRepository) : LogoutClearable {
    var tokens by mutableStateOf(emptyList<ApiTokenDTO>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var revoking by mutableStateOf(emptySet<String>())
        private set
    var error: String? by mutableStateOf(null)
        private set

    val activeTokens: List<ApiTokenDTO>
        get() = tokens.filter { it.isLive() }
    val inactiveTokens: List<ApiTokenDTO>
        get() = tokens.filterNot { it.isLive() }

    suspend fun load() {
        isLoading = true
        error = null
        try {
            error = failure("Couldn't load API tokens. Please try again.") { tokens = repo.list() }
        } finally {
            isLoading = false
        }
    }

    suspend fun revoke(id: String) {
        if (id in revoking) return
        revoking = revoking + id
        error = null
        try {
            var revoked = false
            error = failure("Couldn't revoke the token. Please try again.") {
                repo.revoke(id)
                revoked = true
            }
            if (revoked) load()
        } finally {
            revoking = revoking - id
        }
    }

    fun clearError() {
        error = null
    }

    override fun clearOnLogout() {
        tokens = emptyList()
        error = null
        revoking = emptySet()
        isLoading = false
    }
}

// inlined: fetchConnections, fetchTokens, LoadFailure: `failure`
