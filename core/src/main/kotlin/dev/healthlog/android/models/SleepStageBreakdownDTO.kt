package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.safeServerInt
import kotlinx.serialization.Serializable

/** The stages over many nights, a block of `GET /api/analytics`. */
@Serializable(with = SleepStageBreakdownDTO.Serializer::class)
data class SleepStageBreakdownDTO(
    val windowDays: Int,
    val nights: Int,
    val totalMinutes: Int,
    val stages: Map<SleepStage, Int>,
    /** Oldest first. */
    val perNight: List<SleepStageNight>,
) {
    internal object Serializer : HandWrittenCodable<SleepStageBreakdownDTO>("SleepStageBreakdownDTO") {
        override fun init(c: KeyedDecodingContainer) = SleepStageBreakdownDTO(
            windowDays = SleepRhythmDecoding.minutes(c, "windowDays") ?: 30,
            nights = SleepRhythmDecoding.minutes(c, "nights") ?: 0,
            totalMinutes = SleepRhythmDecoding.minutes(c, "totalMinutes") ?: 0,
            stages = SleepStageMinutes.decode(c.decodeIfPresent<Map<String, Double>>("stages")),
            perNight = c.decodeIfPresent<List<SleepStageNight>>("perNight").orEmpty(),
        )
    }
}

@Serializable(with = SleepStageNight.Serializer::class)
data class SleepStageNight(
    /** The day of waking in the zone of the account. */
    val dayKey: String,
    val stages: Map<SleepStage, Int>,
) {
    val id: String
        get() = dayKey

    /** The height of its column. */
    val stackedMinutes: Int
        get() = SleepStageComposition.stackOrder.sumOf { stages[it] ?: 0 }

    internal object Serializer : HandWrittenCodable<SleepStageNight>("SleepStageNight") {
        override fun init(c: KeyedDecodingContainer) = SleepStageNight(
            dayKey = c.decode<String>("dayKey"),
            stages = SleepStageMinutes.decode(c.decodeIfPresent<Map<String, Double>>("stages")),
        )
    }
}

/** The one block this page wants of a wide answer. */
@Serializable
data class AnalyticsSleepStagesEnvelope(val sleepStages: SleepStageBreakdownDTO? = null)

/** A stage this app does not know, and a number that is none, are left out. */
object SleepStageMinutes {
    fun decode(raw: Map<String, Double>?): Map<SleepStage, Int> = raw.orEmpty().mapNotNull { (key, value) ->
        val stage = SleepStage.entries.fromRawValue(key)
        val minutes = safeServerInt(value)
        if (stage == null || minutes == null) null else stage to minutes.toInt()
    }.toMap()
}

object SleepStageComposition {
    /** From the ground up, the deepest first. */
    val stackOrder: List<SleepStage> = listOf(SleepStage.deep, SleepStage.rem, SleepStage.core, SleepStage.asleep, SleepStage.awake)

    /** [percent] is for the eye, [fraction] for the sum. */
    data class Share(val stage: SleepStage, val minutes: Int, val fraction: Double, val percent: Int) {
        val id: SleepStage
            get() = stage
    }

    /** Without the stages that have no minutes. */
    fun shares(of: Map<SleepStage, Int>): List<Share> {
        val present = stackOrder.mapNotNull { stage -> of[stage]?.takeIf { it > 0 }?.let { stage to it } }
        val total = present.sumOf { it.second }
        return present.map { (stage, minutes) ->
            val fraction = minutes.toDouble() / total
            Share(stage = stage, minutes = minutes, fraction = fraction, percent = (fraction * 100).rounded().toInt())
        }
    }

    fun totals(of: List<SleepStageNight>): Map<SleepStage, Int> {
        val totals = mutableMapOf<SleepStage, Int>()
        for (night in of) for ((stage, minutes) in night.stages) totals[stage] = (totals[stage] ?: 0) + minutes
        return totals
    }

    /** The last [days] nights. */
    fun trailing(nights: List<SleepStageNight>, days: Int): List<SleepStageNight> = if (days > 0) nights.takeLast(days) else nights
}
