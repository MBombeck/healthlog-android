package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/** What the watch made of the session. Reading it never fails: what is no number is missing, and the workout stays. */
@Serializable(with = WorkoutPerformanceDTO.Serializer::class)
data class WorkoutPerformanceDTO(
    /** 0 to 21. */
    val strain: Double? = null,
    /** 0 to 5, like the next. */
    val aerobicTrainingEffect: Double? = null,
    val anaerobicTrainingEffect: Double? = null,
    val trainingLoad: Double? = null,
    val recoveryTimeMin: Double? = null,
    val sweatLossMl: Double? = null,
    val avgPowerW: Double? = null,
    val avgVerticalOscillationMm: Double? = null,
    val avgGroundContactTimeMs: Double? = null,
    /** The share of the left foot in percent. */
    val avgGroundContactBalancePct: Double? = null,
) {
    val hasFigures: Boolean
        get() = listOf(
            strain, aerobicTrainingEffect, anaerobicTrainingEffect, trainingLoad, recoveryTimeMin, sweatLossMl,
            avgPowerW, avgVerticalOscillationMm, avgGroundContactTimeMs, avgGroundContactBalancePct,
        ).any { it != null }

    internal object Serializer : KSerializer<WorkoutPerformanceDTO> {
        override val descriptor = buildClassSerialDescriptor("WorkoutPerformanceDTO")

        override fun deserialize(decoder: Decoder): WorkoutPerformanceDTO {
            val input = decoder as JsonDecoder
            val c = KeyedDecodingContainer(input.decodeJsonElement() as? JsonObject ?: JsonObject(emptyMap()), input.json)
            fun figure(key: String): Double? = tryOrNull { c.decodeIfPresent<Double>(key) }?.takeIf { it.isFinite() }
            return WorkoutPerformanceDTO(
                strain = figure("strain"),
                aerobicTrainingEffect = figure("aerobicTrainingEffect"),
                anaerobicTrainingEffect = figure("anaerobicTrainingEffect"),
                trainingLoad = figure("trainingLoad"),
                recoveryTimeMin = figure("recoveryTimeMin"),
                sweatLossMl = figure("sweatLossMl"),
                avgPowerW = figure("avgPowerW"),
                avgVerticalOscillationMm = figure("avgVerticalOscillationMm"),
                avgGroundContactTimeMs = figure("avgGroundContactTimeMs"),
                avgGroundContactBalancePct = figure("avgGroundContactBalancePct"),
            )
        }

        override fun serialize(encoder: Encoder, value: WorkoutPerformanceDTO) =
            throw SerializationException("WorkoutPerformanceDTO is only read")
    }
}
