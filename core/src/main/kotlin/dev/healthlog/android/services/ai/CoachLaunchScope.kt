package dev.healthlog.android.services.ai

import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** What the person was looking at when they opened the coach, so the conversation begins there. */
data class CoachLaunchScope(
    val metric: CoachScopeSource,
    /** The other half of a pair, such as the pressure beside the medication. */
    val also: List<CoachScopeSource> = emptyList(),
    /** Null: the last 30 days. */
    val window: CoachScopeWindow? = null,
) {
    /** As the request carries it, each source once. */
    val wireScope: CoachScopeWire
        get() = CoachScopeWire(sources = (listOf(metric) + also).distinct().map { it.rawValue }, window = window?.rawValue)
}

/** The words of the server for what the coach may look at first. */
enum class CoachScopeSource(override val rawValue: String) : RawRepresentable {
    bp("bp"),
    weight("weight"),
    pulse("pulse"),
    mood("mood"),
    compliance("compliance"),
    hrv("hrv"),
    sleep("sleep"),
    restingHR("resting_hr"),
    steps("steps"),
    activeEnergy("active_energy"),
    flights("flights"),
    distance("distance"),
    vo2Max("vo2_max"),
    bodyTemp("body_temp"),
    walkingHR("walking_hr"),
    respiratoryRate("respiratory_rate"),
    spo2("spo2"),
    pulseWaveVelocity("pulse_wave_velocity"),
    vascularAge("vascular_age"),
    bodyFat("body_fat"),
    fatMass("fat_mass"),
    fatFreeMass("fat_free_mass"),
    muscleMass("muscle_mass"),
    leanBodyMass("lean_body_mass"),
    boneMass("bone_mass"),
    totalBodyWater("total_body_water"),
    bmi("bmi"),
    visceralFat("visceral_fat"),
    glucose("glucose"),
    walkingSteadiness("walking_steadiness"),
    walkingAsymmetry("walking_asymmetry"),
    walkingDoubleSupport("walking_double_support"),
    walkingStepLength("walking_step_length"),
    walkingSpeed("walking_speed"),
    skinTemp("skin_temp"),
    daylight("daylight"),
    workouts("workouts"),
}

enum class CoachScopeWindow(override val rawValue: String) : RawRepresentable {
    last7days("last7days"), last30days("last30days"), last90days("last90days"), lastYear("lastYear"), allTime("allTime")
}

/** `scope` in the body of the chat. An empty list is left out. */
@Serializable(with = CoachScopeWire.Serializer::class)
data class CoachScopeWire(val sources: List<String>, val window: String?) {
    internal object Serializer : HandWrittenCodable<CoachScopeWire>("CoachScopeWire") {
        override fun init(c: KeyedDecodingContainer) =
            CoachScopeWire(sources = c.decodeIfPresent<List<String>>("sources").orEmpty(), window = c.decodeIfPresent<String>("window"))

        override fun encode(value: CoachScopeWire, c: KeyedEncodingContainer) {
            if (value.sources.isNotEmpty()) c.encode(value.sources, "sources")
            c.encodeIfPresent(value.window, "window")
        }
    }
}

/** Null for a kind the coach has no source for: then it looks at everything. CoachScopeVectorTest holds every kind against iOS. */
val MetricKind.coachScopeSource: CoachScopeSource?
    get() = coachScopeSources[this]

private val coachScopeSources: Map<MetricKind, CoachScopeSource> = mapOf(
    MetricKind.bloodPressure to CoachScopeSource.bp,
    MetricKind.weight to CoachScopeSource.weight,
    MetricKind.pulse to CoachScopeSource.pulse,
    MetricKind.glucose to CoachScopeSource.glucose,
    MetricKind.bodyFat to CoachScopeSource.bodyFat,
    MetricKind.bodyTemperature to CoachScopeSource.bodyTemp,
    MetricKind.spo2 to CoachScopeSource.spo2,
    MetricKind.bodyWater to CoachScopeSource.totalBodyWater,
    MetricKind.boneMass to CoachScopeSource.boneMass,
    MetricKind.sleep to CoachScopeSource.sleep,
    MetricKind.steps to CoachScopeSource.steps,
    MetricKind.restingHeartRate to CoachScopeSource.restingHR,
    MetricKind.hrv to CoachScopeSource.hrv,
    MetricKind.vo2Max to CoachScopeSource.vo2Max,
    MetricKind.walkingSpeed to CoachScopeSource.walkingSpeed,
    MetricKind.walkingAsymmetry to CoachScopeSource.walkingAsymmetry,
    MetricKind.walkingStepLength to CoachScopeSource.walkingStepLength,
    MetricKind.bmi to CoachScopeSource.bmi,
    MetricKind.walkingDoubleSupport to CoachScopeSource.walkingDoubleSupport,
    MetricKind.walkingSteadiness to CoachScopeSource.walkingSteadiness,
    MetricKind.respiratoryRate to CoachScopeSource.respiratoryRate,
    MetricKind.activeEnergy to CoachScopeSource.activeEnergy,
    MetricKind.flightsClimbed to CoachScopeSource.flights,
    MetricKind.distanceWalkingRunning to CoachScopeSource.distance,
    MetricKind.timeInDaylight to CoachScopeSource.daylight,
    MetricKind.fatFreeMass to CoachScopeSource.fatFreeMass,
    MetricKind.leanBodyMass to CoachScopeSource.leanBodyMass,
    MetricKind.muscleMass to CoachScopeSource.muscleMass,
    MetricKind.skinTemperature to CoachScopeSource.skinTemp,
    MetricKind.pulseWaveVelocity to CoachScopeSource.pulseWaveVelocity,
    MetricKind.vascularAge to CoachScopeSource.vascularAge,
    MetricKind.visceralFat to CoachScopeSource.visceralFat,
    MetricKind.walkingHeartRate to CoachScopeSource.walkingHR,
    MetricKind.fatMass to CoachScopeSource.fatMass,
)
