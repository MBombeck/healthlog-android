package dev.healthlog.android.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.services.ai.BYOProviderID
import dev.healthlog.android.services.ai.OnDeviceHealthText
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

/** Which assistant the person chose. */
enum class AIMode(override val rawValue: String) : RawRepresentable {
    none("none"),
    onDevice("onDevice"),

    /** The phone speaks to a provider itself, with a key of one's own. */
    byoKey("byoKey"),
    online("online"),
    ;

    val id: String
        get() = rawValue
}

/**
 * Whether health data may leave for an AI. Nothing is sent before the person
 * agreed, for each provider on its own, and a consent that could not be
 * stored is none. The consents lie in the keychain, the choices still waiting
 * for a key in the defaults; [revision] tells a page that one of them changed.
 */
class AIConsentStore(private val keychain: KeychainStoring, internal val defaults: UserDefaults = UserDefaults.standard) : LogoutClearable {
    var lastCheckedProvider: AIProvider? = null
        private set
    var lastResult = false
        private set

    var revision by mutableIntStateOf(0)
        private set

    /** Counts the wishes to see the consent sheet, also after a no. */
    var explicitPromptToken by mutableIntStateOf(0)
        private set

    /** Whether a page with the text of a model was open. Until then nobody knows what the question is about. */
    var hasAIPage by mutableStateOf(false)
        private set

    fun noteAIPage() {
        hasAIPage = true
    }

    init {
        retireOnDeviceModeIfNeeded()
    }

    internal fun bumpRevision() {
        revision += 1
    }

    /** Keychain and defaults tell nobody when they change, so every read hangs on the counter. */
    private fun trackRevisionRead(): Int = revision

    private fun isGranted(key: String): Boolean {
        trackRevisionRead()
        return keychain.getString(forKey = key) == "granted"
    }

    /** Without a provider nothing is sent, so there is nothing to ask. */
    fun hasConsent(`for`: AIProvider): Boolean {
        if (`for` == AIProvider.unconfigured) return true
        val granted = isGranted(keyPrefix + `for`.rawValue)
        lastCheckedProvider = `for`
        lastResult = granted
        return granted
    }

    fun isAnyProviderGranted(): Boolean = hasServerManagedConsent() || activeGrantedProvider() != null

    fun activeGrantedProvider(): AIProvider? = realProviders.firstOrNull { isGranted(keyPrefix + it.rawValue) }

    /** For the provider of the operator, which names itself to nobody. */
    fun hasServerManagedConsent(): Boolean = isGranted(serverManagedScope)

    fun grantServerManaged() {
        if (!persistGrant(serverManagedScope)) {
            lastResult = false
            bumpRevision()
            return
        }
        forget(serverManagedDeclinedKey)
        setOnlineIntentPending(false)
        lastResult = true
        bumpRevision()
        HLLog.security.info("AI consent granted for server-managed scope")
    }

    /** Remembered, so the sheet does not come up again by itself. */
    fun declineServerManaged() {
        keychain.setStringOrNull(iso8601(HLClock.now()), forKey = serverManagedDeclinedKey)
        lastResult = false
        bumpRevision()
        HLLog.security.info("AI consent declined for server-managed scope")
    }

    fun wasServerManagedDeclined(): Boolean {
        trackRevisionRead()
        return keychain.getString(forKey = serverManagedDeclinedKey) != null
    }

    fun revokeServerManaged() {
        forget(serverManagedScope)
        forget(serverManagedDeclinedKey)
        lastResult = false
        bumpRevision()
        HLLog.security.info("AI consent revoked for server-managed scope")
    }

    // MARK: A key of one's own

    fun hasBYOConsent(`for`: BYOProviderID): Boolean = isGranted(byoKeyPrefix + `for`.rawValue)

    fun isAnyBYOKeyGranted(): Boolean = activeBYOProvider() != null

    fun activeBYOProvider(): BYOProviderID? = BYOProviderID.entries.firstOrNull { hasBYOConsent(`for` = it) }

    /** Comes after the key is stored and the sheet is accepted. Every other way is closed with it. */
    fun grantBYO(`for`: BYOProviderID) {
        if (!persistGrant(byoKeyPrefix + `for`.rawValue)) {
            lastResult = false
            bumpRevision()
            return
        }
        BYOProviderID.entries.filter { it != `for` }.forEach { revokeBYO(`for` = it) }
        setOnDeviceEnabled(false)
        setOnlineIntentPending(false)
        setBYOKeyIntentPending(false)
        realProviders.forEach { revoke(`for` = it) }
        revokeServerManaged()
        lastResult = true
        bumpRevision()
        HLLog.security.info("BYO-key consent granted for ${`for`.rawValue}")
    }

    /** Only the consent. The key itself goes where it is kept. */
    fun revokeBYO(`for`: BYOProviderID) {
        forget(byoKeyPrefix + `for`.rawValue)
        bumpRevision()
    }

    fun revokeAllBYO() = BYOProviderID.entries.forEach { revokeBYO(`for` = it) }

    /** Chosen, but no key yet. Only the picker reads it. */
    val isBYOKeyIntentPending: Boolean
        get() = flag(byoKeyIntentDefaultsKey)

    fun setBYOKeyIntentPending(pending: Boolean) = setFlag(pending, byoKeyIntentDefaultsKey)

    val isOnDeviceEnabled: Boolean
        get() = flag(onDeviceDefaultsKey)

    /** Chosen, but the server has no provider yet. */
    val isOnlineIntentPending: Boolean
        get() = flag(onlineIntentDefaultsKey)

    fun setOnlineIntentPending(pending: Boolean) = setFlag(pending, onlineIntentDefaultsKey)

    /** A consent says more than a choice, and the nearer way comes first. */
    val aiMode: AIMode
        get() = when {
            isAnyBYOKeyGranted() -> AIMode.byoKey
            isAnyProviderGranted() -> AIMode.online
            isOnDeviceEnabled && OnDeviceHealthText.isEnabled -> AIMode.onDevice
            else -> AIMode.none
        }

    fun setOnDeviceEnabled(enabled: Boolean) {
        lastResult = enabled
        setFlag(enabled, onDeviceDefaultsKey)
    }

    // MARK: One provider of the server

    fun declinedAt(`for`: AIProvider): Instant? {
        trackRevisionRead()
        if (`for` == AIProvider.unconfigured) return null
        return keychain.getString(forKey = declinedKeyPrefix + `for`.rawValue)?.let(::iso8601WithFractional)
    }

    fun wasDeclined(`for`: AIProvider): Boolean = declinedAt(`for`) != null

    fun grant(`for`: AIProvider) {
        if (`for` == AIProvider.unconfigured) {
            HLLog.security.warning("AI consent grant skipped: provider unconfigured, no scope to grant")
            return
        }
        lastCheckedProvider = `for`
        if (!persistGrant(keyPrefix + `for`.rawValue)) {
            lastResult = false
            bumpRevision()
            return
        }
        // A yes takes an earlier no away.
        forget(declinedKeyPrefix + `for`.rawValue)
        setOnlineIntentPending(false)
        lastResult = true
        bumpRevision()
        HLLog.security.info("AI consent granted for ${`for`.rawValue}")
    }

    /** Keeps a consent that is there: to take it back is another step. */
    fun decline(`for`: AIProvider) {
        if (`for` == AIProvider.unconfigured) return
        keychain.setStringOrNull(iso8601(HLClock.now()), forKey = declinedKeyPrefix + `for`.rawValue)
        lastCheckedProvider = `for`
        lastResult = false
        bumpRevision()
        HLLog.security.info("AI consent declined for ${`for`.rawValue}")
    }

    /** Back to the beginning: neither a yes nor a no is left. */
    fun revoke(`for`: AIProvider) {
        forget(keyPrefix + `for`.rawValue)
        forget(declinedKeyPrefix + `for`.rawValue)
        lastCheckedProvider = `for`
        lastResult = false
        bumpRevision()
        HLLog.security.info("AI consent revoked for ${`for`.rawValue}")
    }

    /** Another provider is another question. */
    fun revokeAllOthers(keep: AIProvider) = realProviders.filter { it != keep }.forEach { revoke(`for` = it) }

    fun requestExplicitPrompt() {
        explicitPromptToken += 1
    }

    /**
     * Takes a choice from the setup or the settings; they exclude each other.
     * "Online" and "own key" become true only with the consent that follows,
     * until then the choice waits. Without a page to show the sheet on,
     * [requestOnlineConsent] is false.
     */
    fun setMode(mode: AIMode, activeProvider: AIProvider, requestOnlineConsent: Boolean = true): AIMode {
        when (mode) {
            AIMode.none -> closeEveryArm(onDevice = false)
            AIMode.onDevice -> closeEveryArm(onDevice = OnDeviceHealthText.isEnabled)
            AIMode.byoKey -> {
                setOnDeviceEnabled(false)
                setOnlineIntentPending(false)
                setBYOKeyIntentPending(true)
            }
            AIMode.online -> {
                setOnDeviceEnabled(false)
                setBYOKeyIntentPending(false)
                revokeAllBYO()
                if (activeProvider == AIProvider.unconfigured) {
                    setOnlineIntentPending(true)
                } else if (requestOnlineConsent) {
                    setOnlineIntentPending(false)
                    requestExplicitPrompt()
                } else if (!isAnyProviderGranted()) {
                    setOnlineIntentPending(true)
                }
            }
        }
        return aiMode
    }

    private fun closeEveryArm(onDevice: Boolean) {
        setOnDeviceEnabled(onDevice)
        setOnlineIntentPending(false)
        setBYOKeyIntentPending(false)
        revokeAllBYO()
        realProviders.forEach { revoke(`for` = it) }
        revokeServerManaged()
    }

    override fun clearOnLogout() = resetForSessionEnd()

    /** From `AIConsentStore+SessionReset.swift`: the next account is asked anew. */
    fun resetForSessionEnd() {
        closeEveryArm(onDevice = false)
        hasAIPage = false
    }

    /** False: not stored, so not given. The next look asks again. */
    private fun persistGrant(key: String): Boolean = tryOrNull { keychain.setString("granted", forKey = key) } != null ||
        false.also { HLLog.security.error("AI consent grant failed to persist, scope left un-granted: $key") }

    private fun forget(key: String) {
        tryOrNull { keychain.remove(forKey = key) }
    }

    private fun flag(key: String): Boolean {
        trackRevisionRead()
        return defaults.bool(forKey = key)
    }

    private fun setFlag(value: Boolean, key: String) {
        defaults.set(value, forKey = key)
        bumpRevision()
    }

    companion object {
        const val keyPrefix = "ai-consent."
        const val declinedKeyPrefix = "ai-consent-declined."
        const val byoKeyPrefix = "byo-consent."
        const val serverManagedScope = "ai-consent.__server_managed__"
        const val serverManagedDeclinedKey = "ai-consent-declined.__server_managed__"
        const val onDeviceDefaultsKey = "hl.ai.onDeviceEnabled"
        const val onlineIntentDefaultsKey = "hl.ai.onlineIntentPending"
        const val byoKeyIntentDefaultsKey = "hl.ai.byoKeyIntentPending"

        private val realProviders = AIProvider.entries.filter { it != AIProvider.unconfigured }
    }
}

// inlined: bumpRevisionForRetirement: bumpRevision, visible in the module
