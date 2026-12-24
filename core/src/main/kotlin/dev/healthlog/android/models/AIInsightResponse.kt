package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.serializer

/**
 * The answer of `GET /api/insights/comprehensive`: what a model wrote, and in
 * the same body the sums the server worked out ([digest]). A row that cannot
 * be read is left out, it never costs the answer.
 */
@Serializable(with = AIInsightResponse.Serializer::class)
data class AIInsightResponse(
    val summary: String? = null,
    val recommendations: List<Recommendation> = emptyList(),
    val citations: List<Citation> = emptyList(),
    val warnings: List<InsightWarning> = emptyList(),
    val dailyBriefing: DailyBriefing? = null,
    val promptVersion: String? = null,
    /** Any word of the server; [providerLabel] makes a name of it. */
    val provider: String? = null,
    val digest: ComprehensiveDigest? = null,
) {
    val providerLabel: String?
        get() = provider?.ifEmpty { null }?.let { providerFamilyLabel(it) }

    internal object Serializer : HandWrittenCodable<AIInsightResponse>("AIInsightResponse") {
        override fun init(c: KeyedDecodingContainer) = AIInsightResponse(
            summary = c.decodeIfPresent<String>("summary"),
            recommendations = c.decodeLossyArray<Recommendation>("recommendations"),
            citations = c.decodeLossyArray<Citation>("citations"),
            warnings = c.decodeLossyArray<InsightWarning>("warnings"),
            dailyBriefing = c.tryDecode<DailyBriefing>("dailyBriefing"),
            promptVersion = c.decodeIfPresent<String>("promptVersion"),
            provider = c.decodeIfPresent<String>("provider"),
            digest = tryOrNull { c.json.decodeFromJsonElement(ComprehensiveDigest.serializer(), c.values) }?.nonEmpty,
        )

        override fun encode(value: AIInsightResponse, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.summary, "summary")
            c.encode(value.recommendations, "recommendations")
            c.encode(value.citations, "citations")
            c.encode(value.warnings, "warnings")
            c.encodeIfPresent(value.dailyBriefing, "dailyBriefing")
            c.encodeIfPresent(value.promptVersion, "promptVersion")
            c.encodeIfPresent(value.provider, "provider")
            value.digest?.encodeFields(c)
        }
    }

    companion object {
        /** From `Insight.swift`. The family of a model where it is known, else its word made readable. */
        fun providerFamilyLabel(provider: String): String {
            val key = provider.lowercase()
            return when {
                "anthropic" in key || "claude" in key -> "Anthropic"
                "gpt" in key || "openai" in key -> "OpenAI"
                "gemini" in key || "google" in key -> "Gemini"
                else -> provider.replace('_', ' ').replace('-', ' ').split(' ')
                    .joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.titlecase() } }
            }
        }
    }
}

/** The server sends a plain text or an object with every field optional. */
@Serializable(with = Recommendation.Serializer::class)
data class Recommendation(
    val id: String,
    val text: String,
    val severity: RecommendationSeverity,
    val metricSource: MetricSource,
    val rationale: Rationale? = null,
) {
    internal object Serializer : KSerializer<Recommendation> {
        override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Recommendation")

        override fun deserialize(decoder: Decoder): Recommendation {
            val input = decoder as JsonDecoder
            val element = input.decodeJsonElement()
            element.stringValue?.let { return Recommendation(newID(), it, RecommendationSeverity.info, nowhere) }
            val c = KeyedDecodingContainer(element as? JsonObject ?: throw SerializationException("Recommendation is not an object"), input.json)
            return Recommendation(
                id = c.decodeIfPresent<String>("id") ?: newID(),
                text = c.decodeIfPresent<String>("text") ?: "",
                severity = c.decodeIfPresent<RecommendationSeverity>("severity") ?: RecommendationSeverity.info,
                metricSource = c.decodeIfPresent<MetricSource>("metricSource") ?: nowhere,
                rationale = c.decodeIfPresent<Rationale>("rationale"),
            )
        }

        override fun serialize(encoder: Encoder, value: Recommendation) {
            val output = encoder as JsonEncoder
            val c = KeyedEncodingContainer(output.json)
            c.encode(value.id, "id")
            c.encode(value.text, "text")
            c.encode(value.severity, "severity")
            c.encode(value.metricSource, "metricSource")
            c.encodeIfPresent(value.rationale, "rationale")
            output.encodeJsonElement(c.finish())
        }

        private val nowhere = MetricSource(type = "", timeRange = "", summary = "")
        private fun newID() = UUID.randomUUID().toString().uppercase()
    }
}

@Serializable(with = RecommendationSeverity.Serializer::class)
enum class RecommendationSeverity(override val rawValue: String) : RawRepresentable {
    info("info"),
    suggestion("suggestion"),
    important("important"),
    urgent("urgent"),

    /** Shown without a colour and last: neither made harmless nor made urgent. */
    unknown("unknown"),
    ;

    val sortRank: Int
        get() = when (this) {
            unknown -> -1
            info -> 0
            suggestion -> 1
            important -> 2
            urgent -> 3
        }

    object Serializer : TolerantServerEnum<RecommendationSeverity>(
        entries, unknownFallback = unknown, wireVocabulary = "recommendation severity",
    ) {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}

@Serializable
data class Rationale(val dataWindow: String? = null, val comparedTo: String? = null, val deviation: String? = null)

/** [type] is a name of the contract and is never shown as it is. */
@Serializable
data class MetricSource(val type: String, val timeRange: String, val summary: String, val n: Int? = null)

@Serializable
data class Citation(val type: String, val timeRange: String, val summary: String) {
    val id: String
        get() = "$type-$timeRange"
}

@Serializable
data class InsightWarning(val topic: String, val message: String, val severity: WarningSeverity? = null) {
    val id: String
        get() = "$topic-${message.hashCode()}"
}

@Serializable(with = WarningSeverity.Serializer::class)
enum class WarningSeverity(override val rawValue: String) : RawRepresentable {
    info("info"), warning("warning"), important("important"), unknown("unknown");

    object Serializer : TolerantServerEnum<WarningSeverity>(entries, unknownFallback = unknown, wireVocabulary = "warning severity") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}

/** What the server wrote for today. A finding or a signal that cannot be read goes alone. */
@Serializable(with = DailyBriefing.Serializer::class)
data class DailyBriefing(
    val paragraph: String,
    val keyFindings: List<KeyFinding> = emptyList(),
    /** At most three, about now and not about the week. */
    val signalsOfDay: List<DailyBriefingSignal> = emptyList(),
) {
    internal object Serializer : HandWrittenCodable<DailyBriefing>("DailyBriefing") {
        override fun init(c: KeyedDecodingContainer) = DailyBriefing(
            paragraph = AIEvidenceBlock.stripped(c.decode<String>("paragraph")),
            keyFindings = c.decodeLossyArray<KeyFinding>("keyFindings"),
            signalsOfDay = c.decodeLossyArray<DailyBriefingSignal>("signalsOfDay"),
        )

        override fun encode(value: DailyBriefing, c: KeyedEncodingContainer) {
            c.encode(value.paragraph, "paragraph")
            c.encode(value.keyFindings, "keyFindings")
            c.encode(value.signalsOfDay, "signalsOfDay")
        }
    }
}

@Serializable
data class DailyBriefingSignal(
    val sourceMetric: String,
    val tone: KeyFindingTone,
    val headline: String,
    /** One thing to do about it. */
    val nudge: String,
    val delta: String? = null,
) {
    val id: String
        get() = "$sourceMetric-$headline"
}

@Serializable
data class KeyFinding(
    val tone: KeyFindingTone,
    val headline: String,
    val detail: String,
    val delta: String? = null,
    val sourceWindow: String,
    val sourceMetric: String,
) {
    val id: String
        get() = "$sourceMetric-$sourceWindow-$headline"
}

@Serializable(with = KeyFindingTone.Serializer::class)
enum class KeyFindingTone(override val rawValue: String) : RawRepresentable {
    good("good"), watch("watch"), info("info"),

    /** Shown without a colour, never as [good]. */
    unknown("unknown");

    object Serializer : TolerantServerEnum<KeyFindingTone>(entries, unknownFallback = unknown, wireVocabulary = "key finding tone") {
        override fun normalizedWireValue(raw: String): String = raw.lowercase()
    }
}
