package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Whether the consent to AI is given, as the server works it out for this account. */
@Serializable(with = AIConsentStatus.Serializer::class)
enum class AIConsentStatus(override val rawValue: String) : RawRepresentable {
    given("given"),

    /** Only the consent is missing: ask, and say who gets the data. */
    needed("needed"),

    /** Nothing to ask and nothing to take back: a key of one's own, or a model at home. */
    notNeeded("not_needed"),

    /** No verdict. Nothing is given in its place. */
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<AIConsentStatus>(entries, unknownFallback = unknown, wireVocabulary = "AI consent status")
}

/** How the operator reaches the service. */
@Serializable(with = AIConsentRecipientVia.Serializer::class)
enum class AIConsentRecipientVia(override val rawValue: String) : RawRepresentable {
    operatorKey("operator_key"),
    operatorChatGPT("operator_chatgpt"),
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<AIConsentRecipientVia>(entries, unknownFallback = unknown, wireVocabulary = "AI consent recipient via")
}

/** Who gets the data, by the name the server gives. */
data class AIConsentRecipient(val via: AIConsentRecipientVia, val name: String)

/** The block `ai.consent` of `GET /api/auth/me`. */
@Serializable(with = AIStandingConsent.Serializer::class)
data class AIStandingConsent(
    val status: AIConsentStatus,
    val since: Instant? = null,
    /** In the order they are asked. */
    val recipients: List<AIConsentRecipient> = emptyList(),
) {
    /** Null when the server gave no answer this app understands. */
    val verdict: AIConsentStatus?
        get() = status.takeIf { it != AIConsentStatus.unknown }

    val recipientNames: List<String>
        get() = recipients.map { it.name }.distinct()

    /** Without a readable status there is no block at all; a row without a name goes alone. */
    internal object Serializer : HandWrittenCodable<AIStandingConsent>("AIStandingConsent") {
        override fun init(c: KeyedDecodingContainer) = AIStandingConsent(
            status = c.decode<AIConsentStatus>("status"),
            since = c.tryDecode<String>("since")?.let(::iso8601WithFractional),
            recipients = tryOrNull { c.decodeLossyArray<WireRecipient>("recipients") }.orEmpty().mapNotNull { row ->
                val name = row.name?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return@mapNotNull null
                AIConsentRecipient(via = AIConsentRecipientVia.Serializer.of(wireValue = row.via ?: ""), name = name)
            },
        )
    }

    @Serializable
    internal data class WireRecipient(val via: String? = null, val name: String? = null)
}
