package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.StringValueSerializer
import dev.healthlog.android.util.decodeLossyMap
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Where the briefing of the snapshot stands. */
@Serializable(with = DashboardBriefingState.Serializer::class)
sealed class DashboardBriefingState(val rawValue: String) {
    data object Ready : DashboardBriefingState("ready")

    /** The server writes a new one; the last one may still come along as [DashboardSnapshotBriefing.briefingStale]. */
    data object Preparing : DashboardBriefingState("preparing")
    data object Disabled : DashboardBriefingState("disabled")

    /** Nobody will ever write one. Do not wait. */
    data object NoProvider : DashboardBriefingState("no-provider")
    data class Unknown(val raw: String) : DashboardBriefingState(raw)

    internal object Serializer : StringValueSerializer<DashboardBriefingState>("DashboardBriefingState", { it.rawValue }, { of(it) })

    companion object {
        fun of(rawValue: String): DashboardBriefingState =
            listOf(Ready, Preparing, Disabled, NoProvider).firstOrNull { it.rawValue == rawValue } ?: Unknown(rawValue)
    }
}

/**
 * What the app reads of `GET /api/dashboard/snapshot`. A block that is missing
 * or broken is left out; none of them costs the others.
 */
@Serializable(with = DashboardSnapshotBriefing.Serializer::class)
data class DashboardSnapshotBriefing(
    val briefing: DailyBriefing? = null,
    val briefingState: DashboardBriefingState,
    val briefingUpdatedAt: Instant? = null,
    /** An old briefing, shown with its time. */
    val briefingStale: Boolean = false,
    /** Only the rings that have a value today. */
    val scoreRings: List<DashboardScoreRing> = emptyList(),
    val healthScore: HealthScore? = null,
    val briefingAi: AICapabilityState? = null,
    /** Null: the server's judgement could not be read, so there is none. */
    val weightTrend: WeightTrendJudgement? = WeightTrendJudgement.legacyReading,
    val directions: Map<String, TrendVerdict> = emptyMap(),
    /** When the doses of today are due, as the server counts them. */
    val scheduledTodayAt: List<Instant>? = null,
    /** The server is still preparing its sums: no score then means "not yet" and not "too few data". */
    val rollupsWarming: Boolean = false,
    /** The order of the row. Null on a server that has none. */
    val tileOrder: List<String>? = null,
    val tileAttention: Map<String, DashboardTileAttention> = emptyMap(),
    val tileComparison: Map<String, DashboardTileComparison> = emptyMap(),
) {
    /**
     * What to paint, in this order: an old briefing beats every waiting; a
     * finished one shows; without a provider the app says its own sentence.
     */
    val renderPolicy: DashboardBriefingRenderPolicy
        get() {
            if (briefingAi != null && !briefingAi.isAvailable) {
                return if (briefingAi.reason == AIUnavailableReason.noProvider) DashboardBriefingRenderPolicy.DeterministicFallback
                else DashboardBriefingRenderPolicy.Hidden
            }
            if (briefingStale && briefing != null) return DashboardBriefingRenderPolicy.Prose(briefing, asOf = briefingUpdatedAt, stale = true)
            return when (briefingState) {
                DashboardBriefingState.Ready ->
                    if (briefing == null) DashboardBriefingRenderPolicy.DeterministicFallback
                    else DashboardBriefingRenderPolicy.Prose(briefing, asOf = briefingUpdatedAt, stale = false)
                DashboardBriefingState.Disabled -> DashboardBriefingRenderPolicy.Hidden
                DashboardBriefingState.NoProvider, is DashboardBriefingState.Unknown -> DashboardBriefingRenderPolicy.DeterministicFallback
                DashboardBriefingState.Preparing -> DashboardBriefingRenderPolicy.Preparing
            }
        }

    val deliverableBriefing: DailyBriefing?
        get() = (renderPolicy as? DashboardBriefingRenderPolicy.Prose)?.briefing

    internal object Serializer : HandWrittenCodable<DashboardSnapshotBriefing>("DashboardSnapshotBriefing") {
        override fun init(c: KeyedDecodingContainer): DashboardSnapshotBriefing {
            val tiles = tryOrNull { c.nestedContainer("tiles") }
            return DashboardSnapshotBriefing(
                briefing = c.tryDecode<DailyBriefing>("briefing"),
                briefingState = c.decodeIfPresent<DashboardBriefingState>("briefingState") ?: DashboardBriefingState.Unknown(""),
                briefingUpdatedAt = c.decodeDateIfPresent("briefingUpdatedAt"),
                briefingStale = c.decodeIfPresent<Boolean>("briefingStale") ?: false,
                scoreRings = c.lossy<DashboardScoreRing>("scoreRings"),
                healthScore = c.tryDecode<HealthScore>("healthScore"),
                briefingAi = c.tryDecode<AICapabilityState>("briefingAi"),
                weightTrend = decodeWeightTrend(tiles),
                directions = tiles?.decodeLossyMap<TrendVerdict>("directions").orEmpty(),
                scheduledTodayAt = tryOrNull { c.nestedContainer("medsToday") }?.tryDecode<List<String>>("scheduledTodayAt")
                    ?.mapNotNull(::iso8601WithFractional),
                rollupsWarming = c.contains("extras") && c.decodeNil("extras"),
                tileOrder = tiles?.tryDecode<List<String>>("order"),
                tileAttention = tiles?.decodeLossyMap<String>("attention").orEmpty().mapNotNull { (id, raw) ->
                    DashboardTileAttention.entries.fromRawValue(raw)?.let { id to it }
                }.toMap(),
                tileComparison = tiles?.decodeLossyMap<DashboardTileComparison>("comparison").orEmpty(),
            )
        }

        /** No block: what the server documents for that. A block nobody can read: no judgement. */
        private fun decodeWeightTrend(tiles: KeyedDecodingContainer?): WeightTrendJudgement? {
            if (tiles == null || !tiles.contains("weightTrend") || tiles.decodeNil("weightTrend")) return WeightTrendJudgement.legacyReading
            return tiles.tryDecode<WeightTrendJudgement>("weightTrend")
        }
    }
}

sealed interface DashboardBriefingRenderPolicy {
    /** [stale]: with the time of [asOf] beside it. */
    data class Prose(val briefing: DailyBriefing, val asOf: Instant?, val stale: Boolean) : DashboardBriefingRenderPolicy
    data object DeterministicFallback : DashboardBriefingRenderPolicy
    data object Preparing : DashboardBriefingRenderPolicy
    data object Hidden : DashboardBriefingRenderPolicy
}

/** Why a tile moved forward, strongest first. */
enum class DashboardTileAttention(override val rawValue: String) : RawRepresentable { range("range"), change("change"), today("today") }

// inlined: medsToday, extras, tiles, order, attention, comparison: read by their keys
