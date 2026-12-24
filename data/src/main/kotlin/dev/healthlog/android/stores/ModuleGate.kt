package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleAccessDisagreementLog
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** Which areas are on. The server decides; until it has answered, all of them are. */
class ModuleGate(
    private val repo: ModuleGateRepository? = null,
    modules: Map<String, Boolean>? = null,
    moduleAccess: Map<String, ModuleAccessState>? = null,
    private val featureMirror: ServerFeatureMirror = ServerFeatureMirror.shared,
) : LogoutClearable {
    private var modulesState: Map<String, Boolean>? by mutableStateOf(modules)
    var modules: Map<String, Boolean>?
        get() = modulesState
        private set(value) {
            val oldValue = modulesState
            modulesState = value
            if (oldValue != value) modulesObservers.forEach { it(oldValue, value) }
        }

    private val modulesObservers = mutableListOf<(Map<String, Boolean>?, Map<String, Boolean>?) -> Unit>()
    var moduleAccess: Map<String, ModuleAccessState>? by mutableStateOf(moduleAccess)
        private set
    var serverFeatures: ServerFeatures? by mutableStateOf(null)
        private set

    /** `AICapabilityGate.reportsCapabilities`. */
    var reportsAICapabilities by mutableStateOf(false)
        private set

    /** Filled by the same read. */
    var aiCapabilityGate: AICapabilityGate? = null

    /** Told of every change, with the state before and after. */
    fun observeModules(observer: (Map<String, Boolean>?, Map<String, Boolean>?) -> Unit) {
        modulesObservers += observer
    }

    fun isEnabled(key: ModuleKey): Boolean = isEnabled(wireKey = key.wireKey)

    fun isEnabled(wireKey: String): Boolean = modules?.get(wireKey) ?: true

    fun accessState(key: ModuleKey): ModuleAccessState? = accessState(wireKey = key.wireKey)

    fun accessState(wireKey: String): ModuleAccessState? = moduleAccess?.get(wireKey)

    /** The reason, unless it contradicts the flag: then none is known. */
    fun reconciledAccessState(key: ModuleKey): ModuleAccessState? {
        val state = accessState(key) ?: return null
        val on = isEnabled(key)
        if (on == state.impliesEnabled) return state
        ModuleAccessDisagreementLog.note(wireKey = key.wireKey, enabled = on, state = state)
        return null
    }

    fun offReason(key: ModuleKey): String? = reconciledAccessState(key)?.offReason

    fun dashboardDisabledMetricKinds(): Set<MetricKind> =
        ModuleKey.entries.filterNot { isEnabled(it) }.flatMap { it.dashboardMetricKinds }.toSet()

    fun apply(modules: Map<String, Boolean>?, moduleAccess: Map<String, ModuleAccessState>? = null) {
        this.modules = modules
        this.moduleAccess = moduleAccess
    }

    /** The server refused a request because the module is off. Why is not known. */
    fun applyDisabled(wireKey: String) {
        modules = modules.orEmpty() + (wireKey to false)
        moduleAccess = moduleAccess?.minus(wireKey)
    }

    /** Switches a module for the account. It counts at once and goes back when the server refuses. */
    suspend fun setEnabled(key: ModuleKey, enabled: Boolean): Boolean = key.isUserToggleable && setEnabled(wireKey = key.wireKey, enabled = enabled)

    suspend fun setEnabled(wireKey: String, enabled: Boolean): Boolean {
        val repo = repo ?: return false
        // The cycle and the coach have a switch of their own.
        if (ModuleKey.delegated.any { it.wireKey == wireKey }) return false
        val previous = modules
        val previousAccess = moduleAccess
        applyModuleOptimistic(wireKey, enabled)
        try {
            val confirmed = repo.updateModules(mapOf(wireKey to enabled))
            modules = confirmed
            dropAccessEntriesContradicting(confirmed)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            modules = previous
            moduleAccess = previousAccess
            return false
        }
    }

    /** A reason that contradicts the new flag is an old one. */
    private fun dropAccessEntriesContradicting(booleans: Map<String, Boolean>) {
        val access = moduleAccess ?: return
        val kept = access.filter { (wireKey, state) ->
            val on = booleans[wireKey]
            (on == null || on == state.impliesEnabled).also { agrees -> if (!agrees) ModuleAccessDisagreementLog.note(wireKey = wireKey, enabled = on == true, state = state) }
        }
        if (kept.size != access.size) moduleAccess = kept
    }

    fun applyModuleOptimistic(wireKey: String, enabled: Boolean) {
        modules = modules.orEmpty() + (wireKey to enabled)
        moduleAccess = moduleAccess?.plus(wireKey to if (enabled) ModuleAccessState.enabled else ModuleAccessState.disabled)
    }

    /** A failure leaves what is known. */
    suspend fun load() {
        val resolved = tryOrNull { repo?.fetchModuleGateState() } ?: return
        modules = resolved.modules
        moduleAccess = resolved.moduleAccess
        serverFeatures = resolved.features
        featureMirror.store(resolved.features)
        reportsAICapabilities = resolved.reportsAICapabilities
        aiCapabilityGate?.apply(resolved.ai)
        MedicationSnooze.record(serverMinutes = resolved.medicationSnoozeMinutes)
    }

    override fun clearOnLogout() {
        modules = null
        moduleAccess = null
        // It came with the same answer.
        aiCapabilityGate?.clearOnLogout()
        serverFeatures = null
        reportsAICapabilities = false
        featureMirror.store(null)
    }

    companion object {
        fun isEnabled(key: ModuleKey, `in`: Map<String, Boolean>?): Boolean = `in`?.get(key.wireKey) ?: true
    }
}

// omitted: serverFeaturesSink: the uploads of the health data read them, with the sync module
// omitted: cachedDisabledKinds, cachedDisabledKindsModules: twenty-two lookups need no cache
