package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Every part of the health score with its value or the reason it did not count: from the snapshot, or `GET /api/analytics` of an older server. */
@Serializable(with = HealthScorePillarReport.Serializer::class)
data class HealthScorePillarReport(val pillars: List<Pillar>) {
    @Serializable(with = Pillar.Serializer::class)
    data class Pillar(
        val id: HealthScorePillar,
        /** 0 to 100. Null: it did not count. */
        val score: Double?,
        /** Why, as a code of the server. */
        val reason: String?,
        val label: String? = null,
        /** The same as a sentence in the language of the reader. */
        val reasonText: String? = null,
        val weight: Double? = null,
        val band: String? = null,
        val activityParts: HealthScoreActivityParts? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Pillar>("HealthScorePillarReport.Pillar") {
            override fun init(c: KeyedDecodingContainer): Pillar {
                val id = HealthScorePillar.of(c.decode<String>("id"))
                val result = c.nestedContainer("result")
                if (result.decode<String>("status") != "ok") return Pillar(id, score = null, reason = result.decodeIfPresent<String>("reason"))
                val value = tryOrNull { result.nestedContainer("value") }
                return Pillar(
                    id = id,
                    score = value?.decodeIfPresent<Double>("score"),
                    reason = null,
                    band = value?.tryDecode<String>("band"),
                    activityParts = value?.tryDecode<HealthScoreActivityParts>("activityParts"),
                )
            }
        }
    }

    /** Withheld for safety: named with the line that helps, never with a number. */
    val safetyPillars: List<HealthScorePillar>
        get() = safetyRows.map { it.id }

    val scoredPillars: List<Pillar>
        get() = pillars.filter { it.score != null }

    val safetyRows: List<Pillar>
        get() = pillars.filter { it.reason == crisisReason }

    internal object Serializer : HandWrittenCodable<HealthScorePillarReport>("HealthScorePillarReport") {
        override fun init(c: KeyedDecodingContainer): HealthScorePillarReport {
            val shares = tryOrNull { c.nestedContainer("composite").nestedContainer("value") }?.lossy<Share>("weights").orEmpty()
            return HealthScorePillarReport(
                c.decodeLossyArray<Pillar>("pillars").map { pillar ->
                    if (pillar.score == null) pillar else pillar.copy(weight = shares.firstOrNull { it.pillar == pillar.id }?.weight)
                },
            )
        }
    }

    /** One entry of the weights of the composite. */
    @Serializable(with = Share.Serializer::class)
    internal data class Share(val pillar: HealthScorePillar, val weight: Double) {
        internal object Serializer : HandWrittenCodable<Share>("HealthScorePillarReport.Share") {
            override fun init(c: KeyedDecodingContainer) = Share(HealthScorePillar.of(c.decode<String>("id")), c.decode<Double>("weight"))
        }
    }

    companion object {
        const val crisisReason = "crisis_signposting"

        /** The codes a page branches on. Everything else is shown with the sentence of the server. */
        val branchedReasons: Set<String> = setOf(crisisReason, "read_failed")

        /** Swift: `init(snapshot:)`. */
        fun ofSnapshot(rows: List<SnapshotScorePillar>): HealthScorePillarReport = HealthScorePillarReport(
            rows.map { row ->
                Pillar(
                    id = HealthScorePillar.of(row.id),
                    score = row.value,
                    reason = if (row.value == null) row.reasonCode ?: "unavailable" else null,
                    label = row.label?.ifEmpty { null },
                    reasonText = row.reason?.ifEmpty { null },
                    weight = row.weight.takeIf { row.value != null },
                    band = row.band.takeIf { row.value != null },
                )
            },
        )
    }
}

/** `GET /api/analytics`, read for the score alone. */
@Serializable(with = AnalyticsHealthScoreEnvelope.Serializer::class)
data class AnalyticsHealthScoreEnvelope(val healthScore: HealthScorePillarReport?) {
    internal object Serializer : HandWrittenCodable<AnalyticsHealthScoreEnvelope>("AnalyticsHealthScoreEnvelope") {
        override fun init(c: KeyedDecodingContainer) = AnalyticsHealthScoreEnvelope(c.tryDecode<HealthScorePillarReport>("healthScore"))
    }
}

/** `GET /api/insights/score-history`: the score of each day. */
@Serializable(with = ScoreHistoryEnvelope.Serializer::class)
data class ScoreHistoryEnvelope(val points: List<Point>) {
    @Serializable
    data class Point(val day: String, val value: Double)

    /** Oldest first, whatever the order of the answer. */
    val values: List<Double>
        get() = points.sortedBy { it.day }.map { it.value }

    internal object Serializer : HandWrittenCodable<ScoreHistoryEnvelope>("ScoreHistoryEnvelope") {
        override fun init(c: KeyedDecodingContainer) = ScoreHistoryEnvelope(c.decodeIfPresent<List<Point>>("points").orEmpty())
    }
}
