package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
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

// omitted: AIProviderManagedBy, AIProviderState, AIAccountBlock, AICapabilityReading, LegacyAICapabilities, AICapabilityCell: no page of the proof offers an AI action; they come with the coach package
// omitted: user, local, server, configured, managedBy, canConfigure, capabilities, provider, usage, consent, replacingUsage, state, reportsCapabilities, store, resolved, accountReported: members of the types above
// omitted: intValue, stringValue: keys of a map, which are strings here
