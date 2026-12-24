package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** How long the coach thinks before it answers, in the order the settings offer it. */
enum class CoachReasoningLevel(override val rawValue: String) : RawRepresentable {
    off("off"),
    low("low"),
    medium("medium"),
    high("high"),
    ;

    val rank: Int
        get() = ordinal
}

/** `coachReasoning` of `GET /api/auth/me`, worked out by the server. */
@Serializable(with = CoachReasoningState.Serializer::class)
data class CoachReasoningState(
    /** What an answer runs at now. */
    val level: CoachReasoningLevel,
    /** What the person chose. */
    val preference: CoachReasoningLevel,
    val maxLevel: CoachReasoningLevel,
    /** False: switched off by the operator, or the model cannot. */
    val available: Boolean,
    /** False: the model always thinks a little, so the lowest step is called "Minimal". */
    val offIsReal: Boolean,
    /** Who decided: `user`, `admin_off`, `admin_cap`, `cost_cap` or `unsupported`. */
    val source: String? = null,
) {
    val isLocked: Boolean
        get() = !available || maxLevel == CoachReasoningLevel.off

    fun canChoose(candidate: CoachReasoningLevel): Boolean = !isLocked && candidate.rank <= maxLevel.rank

    val isCapped: Boolean
        get() = level != preference && (source == "admin_cap" || source == "cost_cap")

    internal object Serializer : HandWrittenCodable<CoachReasoningState>("CoachReasoningState") {
        override fun init(c: KeyedDecodingContainer) = CoachReasoningState(
            level = c.decodeRaw<CoachReasoningLevel>("level"),
            preference = c.decodeRaw<CoachReasoningLevel>("preference"),
            maxLevel = c.decodeRaw<CoachReasoningLevel>("maxLevel"),
            available = c.decode<Boolean>("available"),
            offIsReal = c.decode<Boolean>("offIsReal"),
            source = c.decodeIfPresent<String>("source"),
        )
    }
}

/** The one field of `GET /api/auth/me`. */
@Serializable(with = AuthMeCoachReasoning.Serializer::class)
data class AuthMeCoachReasoning(val coachReasoning: CoachReasoningState?) {
    internal object Serializer : HandWrittenCodable<AuthMeCoachReasoning>("AuthMeCoachReasoning") {
        override fun init(c: KeyedDecodingContainer) = AuthMeCoachReasoning(c.tryDecode<CoachReasoningState>("coachReasoning"))
    }
}
