package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable

/** Who set the provider up. */
enum class AIManagedBy(val rawValue: String) {
    user("user"),
    local("local"),
    server("server"),
    unknown("unknown"),
    ;

    companion object {
        fun fromWire(raw: String?): AIManagedBy = entries.firstOrNull { it.rawValue == raw } ?: unknown
    }
}

/** Whom a consent would be for. */
sealed interface AIConsentTarget {
    data object Unavailable : AIConsentTarget
    data class Provider(val provider: AIProvider) : AIConsentTarget

    /** The operator's own provider, which the server does not name. */
    data object ProviderOpaque : AIConsentTarget
}

/** `GET /api/user/ai-provider`. The server never hands out a key, only its last digits. */
@Serializable
data class AIProviderConfig(
    val provider: String? = null,
    val model: String? = null,
    val baseUrl: String? = null,
    val hasAnthropicKey: Boolean = false,
    val anthropicKeyPreview: String? = null,
    val hasOpenaiKey: Boolean = false,
    val openaiKeyPreview: String? = null,
    val hasLocalKey: Boolean = false,
    val localModel: String? = null,
    val aiAvailable: Boolean? = null,
    val managedBy: String? = null,
) {
    val resolvedProvider: AIProvider
        get() = AIProvider.fromWire(provider) ?: AIProvider.unconfigured

    /** A server that keeps the model of the local provider apart names it by itself. */
    fun model(`for`: AIProvider): String? = when (`for`) {
        AIProvider.local -> localModel ?: model.takeIf { resolvedProvider == AIProvider.local }
        AIProvider.anthropic, AIProvider.openai -> model.takeUnless { resolvedProvider == AIProvider.local && localModel != null }
        AIProvider.unconfigured, AIProvider.openaiCompatible -> model
    }

    val managedByResolved: AIManagedBy
        get() = AIManagedBy.fromWire(managedBy)

    val aiConsentTarget: AIConsentTarget
        get() = when {
            aiAvailable == false -> AIConsentTarget.Unavailable
            resolvedProvider != AIProvider.unconfigured -> AIConsentTarget.Provider(resolvedProvider)
            aiAvailable == true -> AIConsentTarget.ProviderOpaque
            else -> AIConsentTarget.Unavailable
        }
    val usesProviderOpaqueAIConsent: Boolean
        get() = aiConsentTarget == AIConsentTarget.ProviderOpaque
    val isServerAIAvailable: Boolean
        get() = aiConsentTarget != AIConsentTarget.Unavailable
    val isAIExplicitlyUnavailable: Boolean
        get() = aiAvailable == false

    val isFullyConfigured: Boolean
        get() = aiAvailable ?: when (resolvedProvider) {
            AIProvider.unconfigured -> false
            AIProvider.anthropic -> hasAnthropicKey
            AIProvider.openai -> hasOpenaiKey
            AIProvider.local -> hasLocalKey && !baseUrl.isNullOrEmpty()
            AIProvider.openaiCompatible -> true
        }
    val activeKeyPreview: String?
        get() = when (resolvedProvider) {
            AIProvider.anthropic -> anthropicKeyPreview
            AIProvider.openai -> openaiKeyPreview
            AIProvider.local -> if (hasLocalKey) "•••" else null
            AIProvider.unconfigured, AIProvider.openaiCompatible -> null
        }
}

/** Only what changed is sent. A field that is cleared goes out as null. */
@Serializable(with = AIProviderUpdate.Serializer::class)
data class AIProviderUpdate(
    val provider: RecordPatchField<String> = RecordPatchField.Unchanged,
    val model: RecordPatchField<String> = RecordPatchField.Unchanged,
    val baseUrl: RecordPatchField<String> = RecordPatchField.Unchanged,
    val anthropicKey: RecordPatchField<String> = RecordPatchField.Unchanged,
    val openaiKey: RecordPatchField<String> = RecordPatchField.Unchanged,
    val localKey: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    /** It carries a key, so it never says more about itself. */
    override fun toString() = "AIProviderUpdate"

    internal object Serializer : HandWrittenCodable<AIProviderUpdate>("AIProviderUpdate") {
        override fun init(c: KeyedDecodingContainer): AIProviderUpdate = error("only written")

        override fun encode(value: AIProviderUpdate, c: KeyedEncodingContainer) {
            c.put(value.provider, "provider")
            c.put(value.model, "model")
            c.put(value.baseUrl, "baseUrl")
            c.put(value.anthropicKey, "anthropicKey")
            c.put(value.openaiKey, "openaiKey")
            c.put(value.localKey, "localKey")
        }

        private fun KeyedEncodingContainer.put(field: RecordPatchField<String>, key: String) = when (field) {
            RecordPatchField.Unchanged -> Unit
            RecordPatchField.Clear -> encodeNil(key)
            is RecordPatchField.Set -> encode(field.newValue, key)
        }
    }

    companion object {
        fun setProvider(provider: AIProvider) = AIProviderUpdate(provider = value(provider.wireValue))

        /** Null clears the field. */
        fun value(text: String?): RecordPatchField<String> = text?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear
    }
}

// inlined: aiAvailableResolved, encodeNullableField, isServerFullyConfigured: read in place
