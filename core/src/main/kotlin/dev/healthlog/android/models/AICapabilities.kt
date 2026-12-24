package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeLossyMap
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** What the server can do with AI, each with its own switch. A key this app does not know is skipped. */
enum class AICapabilityKey(override val rawValue: String) : RawRepresentable {
    coach("coach"),
    briefing("briefing"),
    periodNarrative("periodNarrative"),
    statusText("statusText"),
    workoutInsights("workoutInsights"),
    reactionLines("reactionLines"),
    aboutMeQuestions("aboutMeQuestions"),
    documentAi("documentAi"),
    labsOcr("labsOcr"),
    medicationExtract("medicationExtract"),
    supplementLabel("supplementLabel"),
    ;

    /** The switch of the operator that covers this one. */
    val operatorSwitch: String
        get() = when (this) {
            coach, aboutMeQuestions -> "coach"
            briefing, periodNarrative -> "briefing"
            statusText, workoutInsights, reactionLines -> "insightStatus"
            documentAi, labsOcr, medicationExtract, supplementLabel -> "documentAi"
        }

    companion object {
        fun covered(byOperatorSwitch: String): List<AICapabilityKey> = when (byOperatorSwitch) {
            "enabled" -> entries
            "coach" -> listOf(coach, aboutMeQuestions)
            "briefing" -> listOf(briefing, periodNarrative)
            "insightStatus" -> listOf(statusText, workoutInsights, reactionLines)
            "documentAi" -> listOf(documentAi, labsOcr, medicationExtract, supplementLabel)
            else -> emptyList()
        }
    }
}

/** Only the outermost reason. One this app does not know means unavailable. */
@Serializable(with = AIUnavailableReason.Serializer::class)
enum class AIUnavailableReason(override val rawValue: String) : RawRepresentable {
    checkFailed("check_failed"),
    operatorDisabled("operator_disabled"),
    notPermittedForRecord("not_permitted_for_record"),
    moduleDisabled("module_disabled"),
    userDisabled("user_disabled"),
    noProvider("no_provider"),
    consentRequired("consent_required"),
    usageLevel("usage_level"),
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<AIUnavailableReason>(
        AIUnavailableReason.entries, unknownFallback = unknown, wireVocabulary = "AI unavailable reason",
    )
}

@Serializable(with = AICapabilityState.Serializer::class)
data class AICapabilityState(
    val available: Boolean,
    /** Null exactly when [available] is true. */
    val reason: AIUnavailableReason?,
    val onDeviceAllowed: Boolean,
) {
    /** A reason beside `available: true` contradicts the contract and counts as unavailable. */
    val isAvailable: Boolean
        get() = available && reason == null

    val allowsOnDevice: Boolean
        get() = onDeviceAllowed && reason != AIUnavailableReason.unknown

    val offersEntryPoint: Boolean
        get() = isAvailable || allowsOnDevice

    internal object Serializer : HandWrittenCodable<AICapabilityState>("AICapabilityState") {
        override fun init(c: KeyedDecodingContainer) = AICapabilityState(
            available = tryOrNull { c.decodeIfPresent<Boolean>("available") } ?: false,
            reason = tryOrNull { c.decodeIfPresent<AIUnavailableReason>("reason") },
            onDeviceAllowed = tryOrNull { c.decodeIfPresent<Boolean>("onDeviceAllowed") } ?: false,
        )

        override fun encode(value: AICapabilityState, c: KeyedEncodingContainer) {
            c.encode(value.available, "available")
            c.encodeIfPresent(value.reason, "reason")
            c.encode(value.onDeviceAllowed, "onDeviceAllowed")
        }
    }

    companion object {
        /** A server without the `ai` block restricts nothing here. */
        val legacy = AICapabilityState(available = true, reason = null, onDeviceAllowed = true)

        /** A key missing from the block of a server that has one. */
        val absent = AICapabilityState(available = false, reason = AIUnavailableReason.unknown, onDeviceAllowed = false)
    }
}

/** Who set the provider up. */
@Serializable(with = AIProviderManagedBy.Serializer::class)
enum class AIProviderManagedBy(override val rawValue: String) : RawRepresentable {
    user("user"),
    local("local"),
    server("server"),
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<AIProviderManagedBy>(entries, unknownFallback = unknown, wireVocabulary = "AI provider managedBy")
}

@Serializable(with = AIProviderState.Serializer::class)
data class AIProviderState(val configured: Boolean, val managedBy: AIProviderManagedBy?, val canConfigure: Boolean) {
    internal object Serializer : HandWrittenCodable<AIProviderState>("AIProviderState") {
        override fun init(c: KeyedDecodingContainer) = AIProviderState(
            configured = c.tryDecode<Boolean>("configured") ?: false,
            managedBy = c.tryDecode<AIProviderManagedBy>("managedBy"),
            canConfigure = c.tryDecode<Boolean>("canConfigure") ?: false,
        )
    }
}

/** The block `ai` of `GET /api/auth/me`. */
@Serializable(with = AIAccountBlock.Serializer::class)
data class AIAccountBlock(
    val capabilities: Map<AICapabilityKey, AICapabilityState>,
    val provider: AIProviderState? = null,
    /** Null on a server without levels: then there is nothing to set. */
    val usage: AIUsageState? = null,
    val consent: AIStandingConsent? = null,
) {
    fun replacingUsage(next: AIUsageState): AIAccountBlock = copy(usage = next)

    /** The server names every ability it has. One that is missing is not there. */
    fun state(key: AICapabilityKey): AICapabilityState = capabilities[key] ?: AICapabilityState.absent

    /** An ability this app does not know is skipped, a broken one drops alone. */
    internal object Serializer : HandWrittenCodable<AIAccountBlock>("AIAccountBlock") {
        override fun init(c: KeyedDecodingContainer) = AIAccountBlock(
            capabilities = c.decodeLossyMap<AICapabilityState>("capabilities").orEmpty().mapNotNull { (word, state) ->
                val key = AICapabilityKey.entries.fromRawValue(word)
                if (key == null) UnknownServerEnumLog.noteFirstSighting(of = word, vocabulary = "AI capability key", consequence = "skipped")
                key?.let { it to state }
            }.toMap(),
            provider = c.tryDecode<AIProviderState>("provider"),
            usage = c.tryDecode<AIUsageState>("usage"),
            consent = c.tryDecode<AIStandingConsent>("consent"),
        )
    }
}

/** What work outside of a page asks before it starts. */
interface AICapabilityReading {
    fun state(key: AICapabilityKey): AICapabilityState

    /** The server works the consent out itself. */
    val reportsCapabilities: Boolean
        get() = false

    fun isAvailable(key: AICapabilityKey): Boolean = state(key).isAvailable
    fun allowsOnDevice(key: AICapabilityKey): Boolean = state(key).allowsOnDevice
}

/** As if the server had no block. For tests. */
class LegacyAICapabilities : AICapabilityReading {
    override fun state(key: AICapabilityKey): AICapabilityState = AICapabilityState.legacy
}

/** The answer of `AICapabilityGate`, readable from any thread. */
class AICapabilityCell : AICapabilityReading {
    private data class Content(val resolved: Map<AICapabilityKey, AICapabilityState>?, val accountReported: Boolean)

    @Volatile
    private var content = Content(resolved = null, accountReported = false)

    /** Null: the server has no block. */
    fun store(next: Map<AICapabilityKey, AICapabilityState>?, reportsCapabilities: Boolean = false) {
        content = Content(resolved = next, accountReported = reportsCapabilities && next != null)
    }

    override val reportsCapabilities: Boolean
        get() = content.accountReported

    override fun state(key: AICapabilityKey): AICapabilityState {
        val resolved = content.resolved ?: return AICapabilityState.legacy
        return resolved[key] ?: AICapabilityState.absent
    }
}

// inlined: intValue, stringValue: the keys of a map are strings here
