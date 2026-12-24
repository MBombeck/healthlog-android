package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** How much the AI may use, from little to full. */
enum class AIUsageLevel(override val rawValue: String) : RawRepresentable { frugal("frugal"), standard("standard"), full("full") }

/** Who decided the level. */
@Serializable(with = AIUsageSource.Serializer::class)
enum class AIUsageSource(override val rawValue: String) : RawRepresentable {
    user("user"),
    default("default"),

    /** The operator allows less than the person chose. The choice is kept. */
    adminCap("admin_cap"),
    unknown("__UNKNOWN__"),
    ;

    object Serializer : TolerantServerEnum<AIUsageSource>(entries, unknownFallback = unknown, wireVocabulary = "AI usage source")
}

@Serializable(with = AIUsageOption.Serializer::class)
data class AIUsageOption(
    val level: AIUsageLevel,
    /** Not said means no. */
    val allowed: Boolean,
    /** An estimate of the server, null without three days to look at. */
    val estimatedTokensPerDay: Int? = null,
) {
    internal object Serializer : HandWrittenCodable<AIUsageOption>("AIUsageOption") {
        override fun init(c: KeyedDecodingContainer) = AIUsageOption(
            level = c.decodeRaw<AIUsageLevel>("level"),
            allowed = c.tryDecode<Boolean>("allowed") ?: false,
            estimatedTokensPerDay = c.tryDecode<Int>("estimatedTokensPerDay"),
        )
    }
}

/** The block `ai.usage` of `GET /api/auth/me`, and the answer to a change. */
@Serializable(with = AIUsageState.Serializer::class)
data class AIUsageState(
    val level: AIUsageLevel,
    /** Null follows the server. */
    val preference: AIUsageLevel? = null,
    val defaultLevel: AIUsageLevel? = null,
    val maxLevel: AIUsageLevel? = null,
    val source: AIUsageSource = AIUsageSource.default,
    val options: List<AIUsageOption>,
    /** The mean of the last seven full days. */
    val measuredTokensPerDay: Int? = null,
    val measuredDays: Int = 0,
) {
    fun option(level: AIUsageLevel): AIUsageOption? = options.firstOrNull { it.level == level }

    fun canChoose(level: AIUsageLevel): Boolean = option(level)?.allowed == true

    internal object Serializer : HandWrittenCodable<AIUsageState>("AIUsageState") {
        override fun init(c: KeyedDecodingContainer) = AIUsageState(
            level = c.decodeRaw<AIUsageLevel>("level"),
            preference = tryOrNull { c.decodeRawIfPresent<AIUsageLevel>("preference") },
            defaultLevel = tryOrNull { c.decodeRawIfPresent<AIUsageLevel>("defaultLevel") },
            maxLevel = tryOrNull { c.decodeRawIfPresent<AIUsageLevel>("maxLevel") },
            source = c.tryDecode<AIUsageSource>("source") ?: AIUsageSource.unknown,
            options = tryOrNull { c.decodeLossyArray<AIUsageOption>("options") }.orEmpty(),
            measuredTokensPerDay = c.tryDecode<Int>("measuredTokensPerDay"),
            measuredDays = c.tryDecode<Int>("measuredDays") ?: 0,
        )
    }
}

/** Null goes out as null: follow the server. */
@Serializable(with = AIUsagePutRequest.Serializer::class)
data class AIUsagePutRequest(val level: AIUsageLevel?) {
    internal object Serializer : HandWrittenCodable<AIUsagePutRequest>("AIUsagePutRequest") {
        override fun init(c: KeyedDecodingContainer): AIUsagePutRequest = throw SerializationException("AIUsagePutRequest is only written")

        override fun encode(value: AIUsagePutRequest, c: KeyedEncodingContainer) =
            if (value.level == null) c.encodeNil("level") else c.encode(value.level.rawValue, "level")
    }
}
