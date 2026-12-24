package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** One stored pair of `GET /api/insights/patterns`. */
@Serializable
data class CorrelationPattern(
    /** The only name a PATCH takes. */
    val id: String,
    val canonicalKey: String,
    /** An open word; [knownFamily] knows five of them. */
    val family: String,
    val factorKey: String,
    val outcomeKey: String,
    val lagDays: Int,
    val sampleSize: Int,
    val effectSize: Double,
    val pValue: Double,
    val qValue: Double? = null,
    /** Read by nobody. */
    val evidenceHash: String,
    val lastComputedAt: WireDate,
    /** When the person marked the pair as not relevant. The row stays. */
    val dismissedAt: WireDate? = null,
) {
    enum class KnownFamily(override val rawValue: String) : RawRepresentable {
        discoveryRetrospective("DISCOVERY_RETROSPECTIVE"),
        discoveryRecent("DISCOVERY_RECENT"),
        fixed("FIXED"),
        moodTagCrosstab("MOOD_TAG_CROSSTAB"),
        moodFactorCrosstab("MOOD_FACTOR_CROSSTAB"),
    }

    val knownFamily: KnownFamily?
        get() = KnownFamily.entries.fromRawValue(family)

    val isDismissed: Boolean
        get() = dismissedAt != null

    fun matches(factorKey: String, outcomeKey: String, lagDays: Int): Boolean =
        this.factorKey == factorKey && this.outcomeKey == outcomeKey && this.lagDays == lagDays
}

@Serializable
data class CorrelationPatternsResponse(val patterns: List<CorrelationPattern>)

/** The answer of the PATCH. [dismissed] is what holds now, whatever was sent. */
@Serializable
data class CorrelationPatternDismissal(
    val id: String,
    val canonicalKey: String,
    val dismissed: Boolean,
    val dismissedAt: WireDate? = null,
    val evidenceHash: String,
)
