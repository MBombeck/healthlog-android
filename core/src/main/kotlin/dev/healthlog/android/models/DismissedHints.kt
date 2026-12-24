package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** A hint the account can close once and for all: a family, or one member of it, `i18n-banner.fr`. */
@ConsistentCopyVisibility
data class DismissedHint private constructor(val family: Family, val member: String?) {
    constructor(family: Family) : this(family, null)

    enum class Family(override val rawValue: String) : RawRepresentable {
        timelineReadiness("timeline-readiness"),
        aiSetup("ai-setup"),
        aiConsentRequest("ai-consent-request"),
        correlationSeasonal("correlation-seasonal"),
        i18nBanner("i18n-banner"),
        gettingStarted("getting-started"),

        /** Per newest panel, so a newer one brings the card back. */
        labsChanges("labs-changes"),
    }

    val id: String
        get() = if (member == null) family.rawValue else "${family.rawValue}.$member"

    companion object {
        private val memberPattern = Regex("[A-Za-z0-9:_-]{1,64}")

        fun isValidMember(member: String): Boolean = memberPattern.matches(member)

        /** Null for a member the server would refuse, so no such id is ever built. */
        fun of(family: Family, member: String): DismissedHint? = if (isValidMember(member)) DismissedHint(family, member) else null
    }
}

/** The rules of the list, the same as on the server. */
object DismissedHints {
    /** Beyond it the oldest fall away. */
    const val maximum = 200

    fun isDismissed(hint: DismissedHint, `in`: Collection<String>): Boolean = hint.id in `in` || hint.family.rawValue in `in`

    /** [restore] goes first, a family with its members, then [dismiss] comes in once each, newest last. */
    fun next(current: List<String>, dismiss: List<String> = emptyList(), restore: List<String> = emptyList()): List<String> {
        val kept = current.filterNot { id -> restore.any { id == it || id.startsWith("$it.") } }.toMutableList()
        for (id in dismiss) if (id !in kept) kept += id
        return kept.takeLast(maximum)
    }
}

/** `dismissedHints` of `GET /api/auth/me`. */
@Serializable(with = AuthMeDismissedHints.Serializer::class)
data class AuthMeDismissedHints(val dismissedHints: List<String>?) {
    internal object Serializer : HandWrittenCodable<AuthMeDismissedHints>("AuthMeDismissedHints") {
        override fun init(c: KeyedDecodingContainer) = AuthMeDismissedHints(c.tryDecode<List<String>>("dismissedHints"))
    }
}

/** The answer of the PATCH: the list as it is stored now. */
@Serializable
data class DismissedHintsAnswer(val dismissedHints: List<String>)

/** The body of the PATCH. An empty list is left out. */
@Serializable
data class DismissedHintsPatch(val dismiss: List<String>? = null, val restore: List<String>? = null) {
    companion object {
        fun of(dismiss: List<String>, restore: List<String>) = DismissedHintsPatch(dismiss.ifEmpty { null }, restore.ifEmpty { null })
    }
}
