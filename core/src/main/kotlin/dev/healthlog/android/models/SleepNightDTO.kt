package dev.healthlog.android.models

import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlinx.serialization.Serializable

/** `GET /api/sleep/night`: one night as the server puts it together, and the naps of the day. */
@Serializable(with = SleepNightDTO.Serializer::class)
data class SleepNightDTO(
    /** Null: no sleep on this date. */
    val main: SleepSession?,
    /** Shown on their own, never drawn into the night. */
    val naps: List<SleepSession>,
    val overlays: SleepNightOverlays? = null,
    /** How the person found the night, 1 to 5. */
    val rating: Int? = null,
) {
    /** The same night after the person rated it. */
    fun with(rating: Int?): SleepNightDTO = copy(rating = SleepRatingLevel.of(rating)?.rawValue)

    internal object Serializer : HandWrittenCodable<SleepNightDTO>("SleepNightDTO") {
        override fun init(c: KeyedDecodingContainer): SleepNightDTO {
            val main = c.decodeIfPresent<SleepSession>("main")
            // A night put together from a summary has no course a line could lie on.
            val noTimeline = main?.reconstructed == true && main.timeline == null
            return SleepNightDTO(
                main = main,
                naps = c.decodeIfPresent<List<SleepSession>>("naps").orEmpty(),
                overlays = if (noTimeline) null else c.tryDecode<SleepNightOverlays>("overlays"),
                rating = SleepRatingLevel.of(c.tryDecode<Int>("rating"))?.rawValue,
            )
        }
    }
}

/** The night stands in a `data` of its own. */
@Serializable
data class SleepNightEnvelope(val data: SleepNightDTO)

@Serializable(with = SleepSession.Serializer::class)
data class SleepSession(
    /** The day of waking, as midnight UTC. */
    val night: Instant,
    val source: String?,
    val start: Instant,
    val end: Instant,
    val asleepMinutes: Int?,
    val inBedMinutes: Int?,
    val awakeMinutes: Int?,
    val awakenings: Int?,
    /** Only the stages the source reports. */
    val stages: Map<SleepStage, Int>,
    val segments: List<SleepSegment>,
    /** The server worked the order of the stages out itself. Then it says nothing about the real one. */
    val reconstructed: Boolean = false,
    val sourceDiscrepancy: SleepSourceDiscrepancy? = null,
    /** The zone of a night slept elsewhere. */
    val timeZone: String? = null,
    /** On a [reconstructed] night: the order another device recorded. */
    val timeline: SleepNightTimeline? = null,
) {
    internal object Serializer : HandWrittenCodable<SleepSession>("SleepSession") {
        override fun init(c: KeyedDecodingContainer) = SleepSession(
            night = c.decodeDate("night"),
            source = c.decodeIfPresent<String>("source"),
            start = c.decodeDate("start"),
            end = c.decodeDate("end"),
            // The sums come with fractions of a minute.
            asleepMinutes = SleepRhythmDecoding.minutes(c, "asleepMinutes"),
            inBedMinutes = SleepRhythmDecoding.minutes(c, "inBedMinutes"),
            awakeMinutes = SleepRhythmDecoding.minutes(c, "awakeMinutes"),
            awakenings = SleepRhythmDecoding.minutes(c, "awakenings"),
            stages = SleepStageMinutes.decode(c.decodeIfPresent<Map<String, Double>>("stages")),
            // A span nobody can read, or a stage of a later server, goes alone.
            segments = c.decodeLossyArray<SleepSegment>("segments"),
            reconstructed = c.decodeIfPresent<Boolean>("reconstructed") ?: false,
            sourceDiscrepancy = c.tryDecode<SleepSourceDiscrepancy>("sourceDiscrepancy"),
            timeZone = c.tryDecode<String>("timeZone"),
            timeline = c.tryDecode<SleepNightTimeline>("timeline"),
        )
    }
}

/** Two devices do not agree on how long this sleep was. */
@Serializable(with = SleepSourceDiscrepancy.Serializer::class)
data class SleepSourceDiscrepancy(
    val deltaMinutes: Int,
    /** In the order of the server, the longest first. */
    val sources: List<Bucket>,
) {
    @Serializable(with = Bucket.Serializer::class)
    data class Bucket(val source: String, val deviceType: String?, val asleepMinutes: Int) {
        val id: String
            get() = "$source-${deviceType ?: ""}"

        internal object Serializer : HandWrittenCodable<Bucket>("SleepSourceDiscrepancy.Bucket") {
            override fun init(c: KeyedDecodingContainer) = Bucket(
                source = c.decode<String>("source"),
                deviceType = c.decodeIfPresent<String>("deviceType"),
                asleepMinutes = SleepRhythmDecoding.minutes(c, "asleepMinutes") ?: 0,
            )
        }
    }

    internal object Serializer : HandWrittenCodable<SleepSourceDiscrepancy>("SleepSourceDiscrepancy") {
        override fun init(c: KeyedDecodingContainer) = SleepSourceDiscrepancy(
            deltaMinutes = SleepRhythmDecoding.minutes(c, "deltaMinutes") ?: 0,
            sources = c.decodeIfPresent<List<Bucket>>("sources").orEmpty(),
        )
    }
}

/** One stretch in one stage. */
@Serializable(with = SleepSegment.Serializer::class)
data class SleepSegment(val stage: SleepStage, val start: Instant, val end: Instant, val minutes: Int?) {
    val id: String
        get() = "${stage.rawValue}-${start.timeIntervalSince(Instant.EPOCH).swiftDescription()}"

    internal object Serializer : HandWrittenCodable<SleepSegment>("SleepSegment") {
        override fun init(c: KeyedDecodingContainer) = SleepSegment(
            // A row without a stage was asleep, says the server. A stage this app cannot name is an error.
            stage = c.decodeRawIfPresent<SleepStage>("stage") ?: SleepStage.asleep,
            start = c.decodeDate("start"),
            end = c.decodeDate("end"),
            minutes = SleepRhythmDecoding.minutes(c, "minutes"),
        )
    }
}

enum class SleepStage(override val rawValue: String) : RawRepresentable {
    inBed("IN_BED"),
    awake("AWAKE"),

    /** Asleep, and nobody knows in which stage. */
    asleep("ASLEEP"),
    rem("REM"),
    core("CORE"),
    deep("DEEP"),
    ;

    /** From light to deep: the lane it is drawn in. */
    val depthRank: Int
        get() = when (this) {
            awake -> 0
            inBed -> 1
            asleep -> 2
            rem -> 3
            core -> 4
            deep -> 5
        }

    /** The key of its name in the catalogue. */
    val displayKey: String
        get() = when (this) {
            inBed -> "sleep.stage.inBed"
            awake -> "sleep.stage.awake"
            asleep -> "sleep.stage.asleep"
            rem -> "sleep.stage.rem"
            core -> "sleep.stage.core"
            deep -> "sleep.stage.deep"
        }
}

// inlined: LossySegment, segment: `KeyedDecodingContainer.decodeLossyArray`
