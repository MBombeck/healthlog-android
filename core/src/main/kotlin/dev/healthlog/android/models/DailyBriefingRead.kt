package dev.healthlog.android.models

import dev.healthlog.android.cache.EmptyCacheAnswer
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.serializer

/**
 * `GET /api/insights/generate`: the briefing as it is stored. It never makes
 * the server write one while somebody waits; a stale one is renewed behind it.
 */
@Serializable(with = DailyBriefingRead.Serializer::class)
data class DailyBriefingRead(
    val insights: AIInsightResponse?,
    /** The server is writing one. Worth asking again a few times. */
    val revalidating: Boolean = false,
    val hasProvider: Boolean? = null,
    val generationFailed: Boolean = false,
    /** `timeout`, `auth`, `rate-limit` or another word. */
    val generationFailureClass: String? = null,
    /** `ungrounded`: the check for made-up numbers held it back. */
    val briefingOmittedReason: String? = null,
) : EmptyCacheAnswer {
    val isRenderable: Boolean
        get() = renderableText(briefing = insights?.dailyBriefing, summary = insights?.summary) != null

    /** That is the answer of today. The page says so and does not ask again. */
    val isWithheld: Boolean
        get() = briefingOmittedReason == "ungrounded"

    val awaitsBriefing: Boolean
        get() = revalidating && !isRenderable && !isWithheld

    override val isEmptyAnswer: Boolean
        get() = !isRenderable && !isWithheld

    internal object Serializer : HandWrittenCodable<DailyBriefingRead>("DailyBriefingRead") {
        override fun init(c: KeyedDecodingContainer): DailyBriefingRead {
            if (!c.contains("insights") && !c.contains("revalidating") && !c.contains("cached")) {
                // A row from before this read existed: the bare briefing.
                return DailyBriefingRead(insights = tryOrNull { c.json.decodeFromJsonElement(AIInsightResponse.serializer(), c.values) })
            }
            // Each part alone: a briefing nobody can read must not hide the reason why, and the other way round.
            return DailyBriefingRead(
                insights = c.tryDecode<AIInsightResponse>("insights"),
                revalidating = c.tryDecode<Boolean>("revalidating") ?: false,
                hasProvider = c.tryDecode<Boolean>("hasProvider"),
                generationFailed = c.tryDecode<Boolean>("generationFailed") ?: false,
                generationFailureClass = c.tryDecode<String>("generationFailureClass"),
                briefingOmittedReason = c.tryDecode<String>("briefingOmittedReason"),
            )
        }

        override fun encode(value: DailyBriefingRead, c: KeyedEncodingContainer) {
            if (value.insights == null) c.encodeNil("insights") else c.encode(value.insights, "insights")
            c.encode(value.revalidating, "revalidating")
            c.encodeIfPresent(value.hasProvider, "hasProvider")
            c.encode(value.generationFailed, "generationFailed")
            c.encodeIfPresent(value.generationFailureClass, "generationFailureClass")
            c.encodeIfPresent(value.briefingOmittedReason, "briefingOmittedReason")
        }
    }

    companion object {
        /** The one rule for "the card can show it": the paragraph of the briefing, else the summary; a blank text is nothing. */
        fun renderableText(briefing: DailyBriefing?, summary: String?): String? =
            listOf(briefing?.paragraph, AIEvidenceBlock.strippedOrNull(summary))
                .firstNotNullOfOrNull { it?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } }
    }
}

/** What stands in place of a briefing. Never another text in its clothes. */
sealed interface DailyBriefingEmptyState {
    data object Preparing : DailyBriefingEmptyState
    data class Failed(val failureClass: String?) : DailyBriefingEmptyState
    data object Withheld : DailyBriefingEmptyState

    /** Nothing yet; writing one is offered. */
    data object None : DailyBriefingEmptyState
}

// inlined: cached: read by its key alone
