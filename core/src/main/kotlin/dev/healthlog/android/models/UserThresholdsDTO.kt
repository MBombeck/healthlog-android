package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The green band of a metric, by the server's name of it: `GET` and `PUT /api/user/thresholds`. */
@Serializable(with = UserThresholdsResponseDTO.Serializer::class)
data class UserThresholdsResponseDTO(
    /** The person's own where there is one, else the server's. */
    val effective: Map<String, ThresholdRange> = emptyMap(),
    /** Only the person's own. */
    val overrides: Map<String, ThresholdRange> = emptyMap(),
    /** Where a reset leads. */
    val defaults: Map<String, ThresholdRange> = emptyMap(),
) {
    internal object Serializer : HandWrittenCodable<UserThresholdsResponseDTO>("UserThresholdsResponseDTO") {
        override fun init(c: KeyedDecodingContainer): UserThresholdsResponseDTO {
            val entries = tryOrNull { c.decodeIfPresent<Map<String, EffectiveThresholdEntry>>("effective") }.orEmpty()
            return UserThresholdsResponseDTO(
                effective = entries.ranges { it.range },
                overrides = tryOrNull { c.decodeIfPresent<Map<String, ThresholdRange>>("overrides") }.orEmpty(),
                defaults = entries.ranges { it.defaultRange },
            )
        }

        private fun Map<String, EffectiveThresholdEntry>.ranges(of: (EffectiveThresholdEntry) -> ThresholdRange?): Map<String, ThresholdRange> =
            mapNotNull { (metric, entry) -> of(entry)?.let { metric to it } }.toMap()
    }
}

/** What cannot be read is missing. A plain `{ min, max }` of an older server is its own range. */
@Serializable(with = EffectiveThresholdEntry.Serializer::class)
data class EffectiveThresholdEntry(val range: ThresholdRange?, val defaultRange: ThresholdRange?) {
    @Serializable
    private data class TrafficRange(val greenMin: Double, val greenMax: Double)

    internal object Serializer : HandWrittenCodable<EffectiveThresholdEntry>("EffectiveThresholdEntry") {
        override fun init(c: KeyedDecodingContainer): EffectiveThresholdEntry {
            val lo = tryOrNull { c.decodeIfPresent<Double>("min") }
            val hi = tryOrNull { c.decodeIfPresent<Double>("max") }
            if (lo != null && hi != null) return EffectiveThresholdEntry(range = ThresholdRange(min = lo, max = hi), defaultRange = null)
            fun green(key: String): ThresholdRange? =
                tryOrNull { c.decodeIfPresent<TrafficRange>(key) }?.let { ThresholdRange(min = it.greenMin, max = it.greenMax) }
            return EffectiveThresholdEntry(range = green("range"), defaultRange = green("default"))
        }
    }
}

@Serializable
data class ThresholdRange(val min: Double, val max: Double)

@Serializable(with = UserThresholdsUpdateEchoDTO.Serializer::class)
data class UserThresholdsUpdateEchoDTO(val overrides: Map<String, ThresholdRange> = emptyMap()) {
    internal object Serializer : HandWrittenCodable<UserThresholdsUpdateEchoDTO>("UserThresholdsUpdateEchoDTO") {
        override fun init(c: KeyedDecodingContainer) =
            UserThresholdsUpdateEchoDTO(tryOrNull { c.decodeIfPresent<Map<String, ThresholdRange>>("overrides") }.orEmpty())
    }
}

/** Only what changed. The server puts it into what it has. */
typealias ThresholdsUpdatePayload = Map<String, ThresholdRange>

/** The metrics a person can set a target for, with the bounds of the server. */
enum class ThresholdMetric(override val rawValue: String) : RawRepresentable {
    weight("WEIGHT"),
    bloodPressureSys("BLOOD_PRESSURE_SYS"),
    bloodPressureDia("BLOOD_PRESSURE_DIA"),
    pulse("PULSE"),
    bodyFat("BODY_FAT"),
    sleepDuration("SLEEP_DURATION"),
    activitySteps("ACTIVITY_STEPS"),
    bloodGlucoseFasting("BLOOD_GLUCOSE_FASTING"),
    bloodGlucosePostprandial("BLOOD_GLUCOSE_POSTPRANDIAL"),
    bloodGlucoseRandom("BLOOD_GLUCOSE_RANDOM"),
    bloodGlucoseBedtime("BLOOD_GLUCOSE_BEDTIME"),
    totalBodyWater("TOTAL_BODY_WATER"),
    boneMass("BONE_MASS"),
    oxygenSaturation("OXYGEN_SATURATION"),
    ;

    data class Bounds(val min: Double, val max: Double, val unit: String)

    /** In the unit the server stores. Beyond them it refuses. */
    val bounds: Bounds
        get() = when (this) {
            weight -> Bounds(min = 30.0, max = 300.0, unit = "kg")
            bloodPressureSys -> Bounds(min = 80.0, max = 220.0, unit = "mmHg")
            bloodPressureDia -> Bounds(min = 40.0, max = 140.0, unit = "mmHg")
            pulse -> Bounds(min = 30.0, max = 220.0, unit = "bpm")
            bodyFat -> Bounds(min = 3.0, max = 60.0, unit = "%")
            sleepDuration -> Bounds(min = 3.0, max = 14.0, unit = "h")
            activitySteps -> Bounds(min = 0.0, max = 50_000.0, unit = "steps")
            bloodGlucoseFasting, bloodGlucoseBedtime -> Bounds(min = 40.0, max = 400.0, unit = "mg/dL")
            bloodGlucosePostprandial, bloodGlucoseRandom -> Bounds(min = 40.0, max = 500.0, unit = "mg/dL")
            totalBodyWater -> Bounds(min = 5.0, max = 100.0, unit = "kg")
            boneMass -> Bounds(min = 0.5, max = 8.0, unit = "kg")
            oxygenSaturation -> Bounds(min = 50.0, max = 100.0, unit = "%")
        }

    /** The card of the targets this one belongs to. */
    val targetCardType: String?
        get() = when (this) {
            weight -> "WEIGHT"
            bloodPressureSys -> "BLOOD_PRESSURE"
            pulse -> "PULSE"
            bodyFat -> "BODY_FAT"
            sleepDuration -> "SLEEP_DURATION"
            activitySteps -> "ACTIVITY_STEPS"
            bloodPressureDia, bloodGlucoseFasting, bloodGlucosePostprandial, bloodGlucoseRandom, bloodGlucoseBedtime, totalBodyWater,
            boneMass, oxygenSaturation,
            -> null
        }
}
