package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** How much a score moved, against the change that studies call meaningful. The server's judgement. */
@Serializable(with = MentalHealthTrendDTO.Serializer::class)
data class MentalHealthTrendDTO(
    val instrument: MentalHealthInstrument,
    /** How many check-ins there are. */
    val n: Int,
    val threshold: Int,
    val first: ScorePoint,
    val previous: ScorePoint?,
    val latest: ScorePoint,
    val changeFromPrevious: Int?,
    val changeFromFirst: Int?,
    val sincePrevious: Verdict?,
    val sinceFirst: Verdict?,
) {
    enum class Verdict(override val rawValue: String) : RawRepresentable {
        improved("improved"),
        worsened("worsened"),
        withinThreshold("within_threshold"),
    }

    @Serializable
    data class ScorePoint(val score: Int, val takenAt: String)

    internal object Serializer : HandWrittenCodable<MentalHealthTrendDTO>("MentalHealthTrendDTO") {
        override fun init(c: KeyedDecodingContainer) = MentalHealthTrendDTO(
            instrument = c.decode<MentalHealthInstrument>("instrument"),
            n = c.decodeIfPresent<Int>("n") ?: 0,
            threshold = c.decode<Int>("threshold"),
            first = c.decode<ScorePoint>("first"),
            previous = c.decodeIfPresent<ScorePoint>("previous"),
            latest = c.decode<ScorePoint>("latest"),
            changeFromPrevious = c.decodeIfPresent<Int>("changeFromPrevious"),
            changeFromFirst = c.decodeIfPresent<Int>("changeFromFirst"),
            // A word this build does not know leaves its line out.
            sincePrevious = Verdict.entries.fromRawValue(tryOrNull { c.decodeIfPresent<String>("sincePrevious") }),
            sinceFirst = Verdict.entries.fromRawValue(tryOrNull { c.decodeIfPresent<String>("sinceFirst") }),
        )

        override fun encode(value: MentalHealthTrendDTO, c: KeyedEncodingContainer) {
            c.encode(value.instrument, "instrument")
            c.encode(value.n, "n")
            c.encode(value.threshold, "threshold")
            c.encode(value.first, "first")
            c.encodeIfPresent(value.previous, "previous")
            c.encode(value.latest, "latest")
            c.encodeIfPresent(value.changeFromPrevious, "changeFromPrevious")
            c.encodeIfPresent(value.changeFromFirst, "changeFromFirst")
            c.encodeIfPresent(value.sincePrevious?.rawValue, "sincePrevious")
            c.encodeIfPresent(value.sinceFirst?.rawValue, "sinceFirst")
        }
    }
}

/** The history with its trends, as the cache keeps them. */
@Serializable(with = MentalHealthHistorySnapshot.Serializer::class)
data class MentalHealthHistorySnapshot(val assessments: List<MentalHealthAssessmentDTO>, val trends: List<MentalHealthTrendDTO> = emptyList()) {
    internal object Serializer : HandWrittenCodable<MentalHealthHistorySnapshot>("MentalHealthHistorySnapshot") {
        override fun init(c: KeyedDecodingContainer) = MentalHealthHistorySnapshot(
            assessments = c.decodeLossyArray<MentalHealthAssessmentDTO>("assessments"),
            trends = tryOrNull { c.decodeLossyArray<MentalHealthTrendDTO>("trends") }.orEmpty(),
        )

        override fun encode(value: MentalHealthHistorySnapshot, c: KeyedEncodingContainer) {
            c.encode(value.assessments, "assessments")
            c.encode(value.trends, "trends")
        }
    }
}
// omitted: LossyElement: decodeLossyArray does it
// omitted: legacy: a cached row of iOS before the trends; no version of this app wrote one
