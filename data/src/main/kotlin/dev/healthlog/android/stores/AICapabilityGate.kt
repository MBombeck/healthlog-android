package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AIAccountBlock
import dev.healthlog.android.models.AICapabilityCell
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.AIStandingConsent
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.models.AIUsageState

/**
 * What the account may do with AI: the block `ai` of `GET /api/auth/me`, and
 * on top of it what a refusal said since. Every page asks here and works
 * nothing out itself. A server without the block restricts nothing.
 */
class AICapabilityGate(account: AIAccountBlock? = null) : LogoutClearable {
    var account: AIAccountBlock? by mutableStateOf(account)
        private set
    var refusalOverrides: Map<AICapabilityKey, AICapabilityState> by mutableStateOf(emptyMap())
        private set

    /** The same for work that does not belong to a page. */
    val reader = AICapabilityCell()

    init {
        publish()
    }

    val reportsCapabilities: Boolean
        get() = account != null

    /** Null when the server gave no answer this app understands. */
    val standingConsent: AIStandingConsent?
        get() = account?.consent?.takeIf { it.verdict != null }

    fun state(key: AICapabilityKey): AICapabilityState = refusalOverrides[key] ?: account?.state(key) ?: AICapabilityState.legacy

    fun isAvailable(key: AICapabilityKey): Boolean = state(key).isAvailable

    fun allowsOnDevice(key: AICapabilityKey): Boolean = state(key).allowsOnDevice

    fun offersEntryPoint(key: AICapabilityKey): Boolean = state(key).offersEntryPoint

    fun reason(key: AICapabilityKey): AIUnavailableReason? = state(key).let { if (it.isAvailable) null else it.reason }

    /** A fresh answer of the server takes the place of every refusal. */
    fun apply(block: AIAccountBlock?) {
        account = block
        refusalOverrides = emptyMap()
        publish()
    }

    /** Until the next answer, which also works out what the level allows. */
    fun applyUsage(usage: AIUsageState) {
        account = (account ?: return).replacingUsage(usage)
        publish()
    }

    fun applyRefusal(refusal: AIRefusal) {
        if (refusal.affectedCapabilities.isEmpty()) return
        refusalOverrides = refusalOverrides + refusal.affectedCapabilities.associateWith { refusal.impliedState }
        publish()
    }

    override fun clearOnLogout() = apply(null)

    private fun publish() {
        if (account == null && refusalOverrides.isEmpty()) return reader.store(null)
        reader.store(AICapabilityKey.entries.associateWith { state(it) }, reportsCapabilities = account != null)
    }
}
