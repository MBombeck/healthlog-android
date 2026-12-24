package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** What a person lets count for the health score, `/api/auth/me/health-score-config`. */
@Serializable(with = HealthScoreConfig.Serializer::class)
data class HealthScoreConfig(
    val pillars: List<HealthScorePillar>,
    val excludedPillars: List<HealthScorePillar>,
    /** Somebody chose. It does not say that the choice differs from the default. */
    val hasSelection: Boolean,
    val version: Int,
    val changedAt: String? = null,
    /** Missing for an account that never chose: the first write goes without a token. */
    val updatedAt: String? = null,
) {
    internal object Serializer : HandWrittenCodable<HealthScoreConfig>("HealthScoreConfig") {
        override fun init(c: KeyedDecodingContainer) = HealthScoreConfig(
            pillars = c.decodeIfPresent<List<HealthScorePillar>>("pillars").orEmpty(),
            excludedPillars = c.decodeIfPresent<List<HealthScorePillar>>("excludedPillars").orEmpty(),
            hasSelection = c.tryDecode<Boolean>("hasSelection") ?: false,
            version = c.tryDecode<Int>("version") ?: 0,
            changedAt = c.tryDecode<String>("changedAt"),
            updatedAt = c.tryDecode<String>("updatedAt"),
        )
    }
}

/** The body of the PATCH: what counts. The server turns it round. */
@Serializable
data class HealthScoreConfigPatchDTO(val pillars: List<String>) {
    companion object {
        fun of(pillars: List<HealthScorePillar>) = HealthScoreConfigPatchDTO(pillars.map { it.rawValue })
    }
}

/** Why the server refused a selection, `meta.reason` of the 422. */
sealed class HealthScoreBreadthReason(val rawValue: String) {
    data object NoPillarsSelected : HealthScoreBreadthReason("no_pillars_selected")
    data object ThreeDomainsRequired : HealthScoreBreadthReason("three_domains_required")
    data object MeasuredPhysiologicalDomainRequired : HealthScoreBreadthReason("measured_physiological_domain_required")

    /** Explained in general words, never as one of the others. */
    data class Unknown(val raw: String) : HealthScoreBreadthReason(raw)

    companion object {
        fun of(rawValue: String): HealthScoreBreadthReason =
            listOf(NoPillarsSelected, ThreeDomainsRequired, MeasuredPhysiologicalDomainRequired).firstOrNull { it.rawValue == rawValue }
                ?: Unknown(rawValue)
    }
}

/** The codes with which the server refuses a selection for the health score. */
object HealthScoreConfigErrorCode {
    /** The selection gives no score. A [HealthScoreBreadthReason] says why. */
    const val tooNarrow = "health_score_config.too_narrow"

    /** The body was wrong: a mistake of the app. */
    const val invalid = "health_score_config.invalid"
}
