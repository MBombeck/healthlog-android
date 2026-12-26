package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.models.AIProviderUpdate
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The provider the account has on its server, and the draft of the form. A key is only ever sent, never shown again. */
class AIProviderStore(private val repo: AIProviderRepository, private val swr: SWRCoordinator? = null) : LogoutClearable {
    var config: AIProviderConfig? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var didJustSave by mutableStateOf(false)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    var draftProvider by mutableStateOf(AIProvider.unconfigured)
        private set
    var draftModel by mutableStateOf("")
    var draftBaseUrl by mutableStateOf("")
    var draftAPIKey by mutableStateOf("")

    suspend fun load() {
        try {
            if (swr == null) {
                isLoading = true
                error = null
                return reporting({ error = it }) { applyConfig(repo.config()) }
            }
            swr.observe<AIProviderConfig>(CacheKey.AiProviderConfig) { repo.config() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> {
                        isLoading = true
                        error = null
                    }
                    is SWRState.Cached -> adopt(state.value, isStale = true)
                    is SWRState.Fresh -> {
                        adopt(state.value, isStale = false)
                        error = null
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let { adopt(it, isStale = true) }
                        if (state.error.deniesData) config = null
                        isShowingStaleCache = config != null
                        isLoading = false
                        error = state.error
                    }
                }
            }
        } finally {
            isLoading = false
        }
    }

    /** What is typed stays: only the first answer fills the form. */
    private fun adopt(value: AIProviderConfig, isStale: Boolean) {
        val isFirstLoad = config == null
        config = value
        isShowingStaleCache = isStale
        isLoading = false
        if (isFirstLoad) applyDraftsFrom(value)
    }

    suspend fun save() = writing {
        val updated = repo.update(buildSavePatch())
        applyConfig(updated)
        swr?.writeThrough(CacheKey.AiProviderConfig, updated)
        didJustSave = true
    }

    private suspend fun writing(body: suspend () -> Unit) {
        if (isSaving) return
        isSaving = true
        error = null
        try {
            reporting({ error = it }, body)
        } finally {
            isSaving = false
        }
    }

    internal fun buildSavePatch(): AIProviderUpdate {
        val patch = withKey(draftAPIKey.trimmingWhitespacesAndNewlines().ifEmpty { null }) ?: AIProviderUpdate()
        return patch.copy(
            provider = AIProviderUpdate.value(draftProvider.wireValue),
            model = if (modelChanged) AIProviderUpdate.value(draftModel.trimmingWhitespacesAndNewlines().ifEmpty { null }) else patch.model,
            baseUrl = if (baseUrlChanged) AIProviderUpdate.value(draftBaseUrl.trimmingWhitespacesAndNewlines().ifEmpty { null }) else patch.baseUrl,
        )
    }

    /** The key in the field of the chosen provider. Null without a key, or for a provider that takes none. */
    private fun withKey(key: String?): AIProviderUpdate? = key?.let { keyPatch(it) }

    private fun keyPatch(key: String?): AIProviderUpdate? {
        val value = AIProviderUpdate.value(key)
        return when (draftProvider) {
            AIProvider.anthropic -> AIProviderUpdate(anthropicKey = value)
            AIProvider.openai -> AIProviderUpdate(openaiKey = value)
            AIProvider.local -> AIProviderUpdate(localKey = value)
            AIProvider.unconfigured, AIProvider.openaiCompatible -> null
        }
    }

    suspend fun clearAPIKey() {
        val patch = keyPatch(null) ?: return
        writing {
            val updated = repo.update(patch)
            applyConfig(updated)
            swr?.writeThrough(CacheKey.AiProviderConfig, updated)
        }
    }

    fun selectProvider(provider: AIProvider) {
        if (provider == draftProvider) return
        draftProvider = provider
        config?.let { draftModel = it.model(`for` = provider).orEmpty() }
    }

    fun acknowledgeSaved() {
        didJustSave = false
    }

    private val modelChanged: Boolean
        get() = draftProvider.supportsModelOverride && draftModel.trimmingWhitespacesAndNewlines() != config?.model(`for` = draftProvider).orEmpty()
    private val baseUrlChanged: Boolean
        get() = draftProvider.supportsBaseUrl && draftBaseUrl.trimmingWhitespacesAndNewlines() != config?.baseUrl.orEmpty()
    val hasUnsavedChanges: Boolean
        get() = draftAPIKey.isNotEmpty() || config?.let { draftProvider != it.resolvedProvider || modelChanged || baseUrlChanged } == true

    val serverProvider: AIProvider
        get() = config?.resolvedProvider ?: AIProvider.unconfigured
    val usesProviderOpaqueAIConsent: Boolean
        get() = config?.usesProviderOpaqueAIConsent == true
    val isServerAIAvailable: Boolean
        get() = config?.isServerAIAvailable == true
    val isServerFullyConfigured: Boolean
        get() = config?.isFullyConfigured ?: false
    val serverKeyPreview: String?
        get() = config?.activeKeyPreview

    override fun clearOnLogout() {
        config = null
        isLoading = false
        isSaving = false
        error = null
        didJustSave = false
        isShowingStaleCache = false
        draftProvider = AIProvider.unconfigured
        draftModel = ""
        draftBaseUrl = ""
        draftAPIKey = ""
    }

    private fun applyConfig(fresh: AIProviderConfig) {
        config = fresh
        applyDraftsFrom(fresh)
    }

    private fun applyDraftsFrom(fresh: AIProviderConfig) {
        draftProvider = fresh.resolvedProvider
        draftModel = fresh.model(`for` = fresh.resolvedProvider).orEmpty()
        draftBaseUrl = fresh.baseUrl.orEmpty()
        draftAPIKey = ""
    }
}

// inlined: loadDirect: load without a cache
// omitted: StoreEffectDiagnostics: a load that was cut short is no event here, `finally` clears the spinner
