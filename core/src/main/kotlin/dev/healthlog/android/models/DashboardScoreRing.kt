package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** The scores that can stand as a ring at the top of the home page. */
enum class ScoreRingID(override val rawValue: String) : RawRepresentable {
    readiness("READINESS"),
    recovery("RECOVERY_SCORE"),
    sleepScore("SLEEP_SCORE"),
    medCompliance("MED_COMPLIANCE"),
    ;

    val label: String
        get() = when (this) {
            readiness -> localized("Readiness")
            recovery -> localized("Recovery")
            sleepScore -> localized("Sleep score")
            medCompliance -> localized("Medication")
        }

    companion object {
        const val maxSelected = 3

        /** The one ring that needs no device on the wrist. */
        val defaultSelection: List<ScoreRingID> = listOf(medCompliance)
    }
}

/** A place in the order of the rings: the scores and the health score that always stands among them. */
enum class HeroRingID(override val rawValue: String) : RawRepresentable {
    healthScore("HEALTH_SCORE"),
    readiness("READINESS"),
    recovery("RECOVERY_SCORE"),
    sleepScore("SLEEP_SCORE"),
    medCompliance("MED_COMPLIANCE"),

    /** Where the cycle stands today, from server 1.51 on. Never among the rings of the snapshot. */
    cycle("CYCLE"),
    ;

    /** Null for the health score and the cycle. */
    val scoreRing: ScoreRingID?
        get() = ScoreRingID.entries.fromRawValue(rawValue)

    val label: String
        get() = when (this) {
            healthScore -> localized("Health score")
            cycle -> localized("Cycle")
            readiness, recovery, sleepScore, medCompliance -> scoreRing?.label ?: rawValue
        }

    companion object {
        /** Before server 1.51: the health score and up to three others. */
        const val maxOrderLength = ScoreRingID.maxSelected + 1

        /** Swift: `init(_ ring:)`. */
        fun of(ring: ScoreRingID): HeroRingID = when (ring) {
            ScoreRingID.readiness -> readiness
            ScoreRingID.recovery -> recovery
            ScoreRingID.sleepScore -> sleepScore
            ScoreRingID.medCompliance -> medCompliance
        }

        /** The rule of the server: what is still chosen keeps its place, what is new goes to the end. */
        fun resolved(order: List<HeroRingID>?, selected: List<ScoreRingID>): List<HeroRingID> {
            val available = listOf(healthScore) + selected.map { of(it) }
            val kept = order.orEmpty().filter { it in available }.distinct()
            return (kept + available.filter { it !in kept }).take(maxOrderLength)
        }
    }
}

/** One ring of `GET /api/dashboard/snapshot`. */
@Serializable(with = DashboardScoreRing.Serializer::class)
data class DashboardScoreRing(
    val id: ScoreRingID,
    val score: Int,
    /** `green`, `yellow` or `red`, as the server says it. */
    val band: String?,
    /** Only for the medication: the doses behind the score. */
    val doses: Doses? = null,
    /** False: the score is of an earlier day. */
    val fresh: Boolean? = null,
    /** The day it is of, `YYYY-MM-DD`. */
    val asOfDay: String? = null,
    /** The device a recovery score comes from. */
    val source: String? = null,
) {
    @Serializable
    data class Doses(val taken: Int, val scheduled: Int)

    val isStale: Boolean
        get() = fresh == false

    /** A score of an earlier day is no number for the middle of the ring. */
    val shownScore: Int?
        get() = if (isStale) null else score

    val shownBand: String?
        get() = if (isStale) null else band

    val fraction: Double
        get() = (shownScore ?: 0).toDouble().div(100).coerceIn(0.0, 1.0)

    val label: String
        get() = id.label

    /** "1/3", only for the medication. */
    val dosesCaption: String?
        get() = doses?.let { "${it.taken}/${it.scheduled}" }

    /** Without an id and a score there is no ring. Everything else may be missing or broken. */
    internal object Serializer : HandWrittenCodable<DashboardScoreRing>("DashboardScoreRing") {
        override fun init(c: KeyedDecodingContainer) = DashboardScoreRing(
            id = c.decodeRaw<ScoreRingID>("id"),
            score = c.decode<Int>("score"),
            band = c.tryDecode<String>("band"),
            doses = c.tryDecode<Doses>("doses"),
            fresh = c.tryDecode<Boolean>("fresh"),
            asOfDay = c.tryDecode<String>("asOfDay"),
            source = c.tryDecode<String>("source"),
        )

        override fun encode(value: DashboardScoreRing, c: KeyedEncodingContainer) {
            c.encode(value.id.rawValue, "id")
            c.encode(value.score, "score")
            c.encodeIfPresent(value.band, "band")
            c.encodeIfPresent(value.doses, "doses")
            c.encodeIfPresent(value.fresh, "fresh")
            c.encodeIfPresent(value.asOfDay, "asOfDay")
            c.encodeIfPresent(value.source, "source")
        }
    }
}

// inlined: SkipUnknown, ring: `KeyedDecodingContainer.decodeLossyArray` leaves out a ring this app cannot name
