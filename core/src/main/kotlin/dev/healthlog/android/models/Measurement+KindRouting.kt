package dev.healthlog.android.models

import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs

/** The newest reading whose kind has a name here. One of an unknown kind stays in the list and is never the headline. See [LatestReadingRule]. */
fun Measurement.Companion.latestNamedReading(`in`: List<Measurement>): Measurement? =
    LatestReadingRule.pick(`in`, kind = { it.kind }, at = { it.recordedAt })

/**
 * **Which reading "last recorded" means.**
 *
 * The newest one of a kind this app can name. The total of a day (steps and the
 * others) never counts: the page holds single samples of them, and a sample is
 * not the day. A pulse taken with a blood pressure is part of it, so the blood
 * pressure stands.
 */
object LatestReadingRule {
    /** Seconds. A pulse this close to a blood pressure is its own: the server files the cuff's pulse as a row of the reading's time. */
    const val ownPulseReach = 60.0

    fun <Row> pick(rows: List<Row>, kind: (Row) -> MetricKind, at: (Row) -> Instant): Row? {
        val newest = rows.filter { !kind(it).isUnknown && !kind(it).isCumulative }.maxByOrNull(at) ?: return null
        if (kind(newest) != MetricKind.pulse) return newest
        return rows.filter { kind(it) == MetricKind.bloodPressure && abs(at(it).timeIntervalSince(at(newest))) < ownPulseReach }
            .maxByOrNull(at) ?: newest
    }
}

/** A day is the sum of its readings, never one of them. */
val MetricKind.isCumulative: Boolean
    get() = when (this) {
        MetricKind.steps, MetricKind.activeEnergy, MetricKind.flightsClimbed, MetricKind.distanceWalkingRunning, MetricKind.timeInDaylight,
        MetricKind.exerciseMinutes, MetricKind.standMinutes, MetricKind.standHours, MetricKind.mindfulMinutes,
        MetricKind.basalEnergy, MetricKind.cyclingDistance, MetricKind.rowingDistance, MetricKind.wheelchairPushes, MetricKind.wheelchairDistance,
        -> true
        else -> false
    }

/** Counts that happen so rarely that minimum, mean and maximum would be the same number. */
val MetricKind.suppressesAggregateStats: Boolean
    get() = this == MetricKind.falls || this == MetricKind.breathingDisturbances || this == MetricKind.sleepDisturbanceCount

/** Measured many times a minute, so the list draws such a run as one row. Nothing is dropped. */
val MetricKind.isHighFrequencyVital: Boolean
    get() = this == MetricKind.pulse || this == MetricKind.respiratoryRate || this == MetricKind.spo2

/** Its readings come from the series of the days: they would push everything else out of a page of 400. */
val MetricKind.prefersSeriesForRecent: Boolean
    get() = this == MetricKind.steps

/** The type of the server whose `count` says that there are readings at all. Blood pressure counts its systolic half. */
val MetricKind.availabilitySummaryKey: String?
    get() = availabilityKeyTable[this]

private val availabilityKeyTable: Map<MetricKind, String> = mapOf(
    MetricKind.weight to "WEIGHT",
    MetricKind.bloodPressure to "BLOOD_PRESSURE_SYS",
    MetricKind.pulse to "PULSE",
    MetricKind.glucose to "BLOOD_GLUCOSE",
    MetricKind.bodyFat to "BODY_FAT",
    MetricKind.bodyTemperature to "BODY_TEMPERATURE",
    MetricKind.spo2 to "OXYGEN_SATURATION",
    MetricKind.bodyWater to "TOTAL_BODY_WATER",
    MetricKind.boneMass to "BONE_MASS",
    MetricKind.sleep to "SLEEP_DURATION",
    MetricKind.steps to "ACTIVITY_STEPS",
    MetricKind.restingHeartRate to "RESTING_HEART_RATE",
    MetricKind.hrv to "HEART_RATE_VARIABILITY",
    MetricKind.vo2Max to "VO2_MAX",
    MetricKind.walkingSpeed to "WALKING_SPEED",
    MetricKind.walkingAsymmetry to "WALKING_ASYMMETRY",
    MetricKind.walkingStepLength to "WALKING_STEP_LENGTH",
    MetricKind.bmi to "BODY_MASS_INDEX",
    MetricKind.walkingDoubleSupport to "WALKING_DOUBLE_SUPPORT",
    MetricKind.walkingSteadiness to "WALKING_STEADINESS",
    MetricKind.respiratoryRate to "RESPIRATORY_RATE",
    MetricKind.audioExposureEnvironment to "AUDIO_EXPOSURE_ENV",
    MetricKind.audioExposureHeadphone to "AUDIO_EXPOSURE_HEADPHONE",
    MetricKind.activeEnergy to "ACTIVE_ENERGY_BURNED",
    MetricKind.flightsClimbed to "FLIGHTS_CLIMBED",
    MetricKind.distanceWalkingRunning to "WALKING_RUNNING_DISTANCE",
    MetricKind.timeInDaylight to "TIME_IN_DAYLIGHT",
    MetricKind.fatFreeMass to "FAT_FREE_MASS",
    MetricKind.leanBodyMass to "LEAN_BODY_MASS",
    MetricKind.muscleMass to "MUSCLE_MASS",
    MetricKind.skinTemperature to "SKIN_TEMPERATURE",
    MetricKind.pulseWaveVelocity to "PULSE_WAVE_VELOCITY",
    MetricKind.vascularAge to "VASCULAR_AGE",
    MetricKind.visceralFat to "VISCERAL_FAT",
    MetricKind.walkingHeartRate to "WALKING_HEART_RATE_AVERAGE",
    MetricKind.fatMass to "FAT_MASS",
    MetricKind.falls to "FALL_COUNT",
    MetricKind.sixMinuteWalk to "SIX_MINUTE_WALK_DISTANCE",
    MetricKind.stairAscentSpeed to "STAIR_ASCENT_SPEED",
    MetricKind.stairDescentSpeed to "STAIR_DESCENT_SPEED",
    MetricKind.breathingDisturbances to "BREATHING_DISTURBANCES",
    MetricKind.cardioRecovery to "CARDIO_RECOVERY",
    MetricKind.wristTemperature to "WRIST_TEMPERATURE",
    MetricKind.averageHeartRate to "AVERAGE_HEART_RATE",
    MetricKind.maxHeartRate to "MAX_HEART_RATE",
    MetricKind.sleepDisturbanceCount to "SLEEP_DISTURBANCE_COUNT",
    MetricKind.ansCharge to "ANS_CHARGE",
    MetricKind.cardioLoad to "CARDIO_LOAD",
    MetricKind.sleepScore to "SLEEP_SCORE",
    MetricKind.bodyTemperatureDeviation to "BODY_TEMPERATURE_DEVIATION",
    MetricKind.painNRS to "PAIN_NRS",
    MetricKind.gripStrength to "GRIP_STRENGTH",
    MetricKind.waistCircumference to "WAIST_CIRCUMFERENCE",
    MetricKind.waistToHeight to "WAIST_TO_HEIGHT",
    MetricKind.phq9Score to "PHQ9_SCORE",
    MetricKind.gad7Score to "GAD7_SCORE",
    MetricKind.who5Score to "WHO5_SCORE",
    MetricKind.sciScore to "SCI_SCORE",
    MetricKind.recoveryScore to "RECOVERY_SCORE",
    MetricKind.stressScore to "STRESS_SCORE",
    MetricKind.strainScore to "STRAIN_SCORE",
    MetricKind.hrvRMSSD to "HRV_RMSSD",
    MetricKind.dayStrain to "DAY_STRAIN",
    MetricKind.workoutStrain to "WORKOUT_STRAIN",
    MetricKind.sleepPerformance to "SLEEP_PERFORMANCE",
    MetricKind.sleepEfficiency to "SLEEP_EFFICIENCY",
    MetricKind.sleepConsistency to "SLEEP_CONSISTENCY",
    MetricKind.sleepNeed to "SLEEP_NEED",
    MetricKind.sleepDebt to "SLEEP_DEBT",
    MetricKind.energyExpenditureKJ to "ENERGY_EXPENDITURE_KJ",
    MetricKind.resilience to "RESILIENCE",
    MetricKind.irregularRhythmNotification to "IRREGULAR_RHYTHM_NOTIFICATION",
    MetricKind.highHeartRateEvent to "HIGH_HEART_RATE_EVENT",
    MetricKind.lowHeartRateEvent to "LOW_HEART_RATE_EVENT",
    MetricKind.walkingSteadinessEvent to "WALKING_STEADINESS_EVENT",
    MetricKind.breathingDisturbanceEvent to "BREATHING_DISTURBANCE_EVENT",
    MetricKind.audioExposureEvent to "AUDIO_EXPOSURE_EVENT",
    MetricKind.bodyBattery to "BODY_BATTERY",
    MetricKind.stressLevel to "STRESS_LEVEL",
    MetricKind.trainingReadiness to "TRAINING_READINESS",
    MetricKind.acuteTrainingLoad to "ACUTE_TRAINING_LOAD",
    MetricKind.exerciseMinutes to "EXERCISE_MINUTES",
    MetricKind.standMinutes to "STAND_MINUTES",
    MetricKind.standHours to "STAND_HOURS",
    MetricKind.mindfulMinutes to "MINDFUL_MINUTES",
    MetricKind.stateOfMindValence to "STATE_OF_MIND_VALENCE",
    MetricKind.afibBurden to "AFIB_BURDEN",
    MetricKind.bloodKetones to "BLOOD_KETONES",
    MetricKind.basalEnergy to "BASAL_ENERGY_BURNED",
    MetricKind.indoorCO2 to "INDOOR_CO2",
    MetricKind.indoorTemperature to "INDOOR_TEMPERATURE",
    MetricKind.indoorHumidity to "INDOOR_HUMIDITY",
    MetricKind.insulinDelivery to "INSULIN_DELIVERY",
    MetricKind.peakExpiratoryFlow to "PEAK_EXPIRATORY_FLOW",
    MetricKind.fev1 to "FEV1",
    MetricKind.fvc to "FVC",
    MetricKind.inhalerUsage to "INHALER_USAGE",
    MetricKind.runningPower to "RUNNING_POWER",
    MetricKind.runningSpeed to "RUNNING_SPEED",
    MetricKind.runningStrideLength to "RUNNING_STRIDE_LENGTH",
    MetricKind.runningVerticalOscillation to "RUNNING_VERTICAL_OSCILLATION",
    MetricKind.runningGroundContactTime to "RUNNING_GROUND_CONTACT_TIME",
    MetricKind.cyclingDistance to "CYCLING_DISTANCE",
    MetricKind.rowingDistance to "ROWING_DISTANCE",
    MetricKind.wheelchairPushes to "WHEELCHAIR_PUSHES",
    MetricKind.wheelchairDistance to "WHEELCHAIR_DISTANCE",
    MetricKind.rowingSpeed to "ROWING_SPEED",
    MetricKind.physicalEffort to "PHYSICAL_EFFORT",
    MetricKind.workoutEffortScore to "WORKOUT_EFFORT_SCORE",
    MetricKind.estimatedWorkoutEffortScore to "ESTIMATED_WORKOUT_EFFORT_SCORE",
    MetricKind.hypertensionEvent to "HYPERTENSION_EVENT",
    MetricKind.lowCardioFitnessEvent to "LOW_CARDIO_FITNESS_EVENT",
    MetricKind.bleedingAfterMenopause to "BLEEDING_AFTER_MENOPAUSE",
    MetricKind.menopausalState to "MENOPAUSAL_STATE",
    // Server 1.51.
    MetricKind.extracellularWater to "EXTRACELLULAR_WATER",
    MetricKind.intracellularWater to "INTRACELLULAR_WATER",
    MetricKind.nerveResponseScore to "NERVE_RESPONSE_SCORE",
    MetricKind.moderateActivityMinutes to "MODERATE_ACTIVITY_MINUTES",
    MetricKind.vigorousActivityMinutes to "VIGOROUS_ACTIVITY_MINUTES",
    // Written by the rating of a night, not measured.
    MetricKind.sleepQualitySelf to "SLEEP_QUALITY_SELF",
    MetricKind.papUsage to "PAP_USAGE",
    MetricKind.papAhi to "PAP_AHI",
    MetricKind.papLeak to "PAP_LEAK",
    MetricKind.papPressure to "PAP_PRESSURE",
    MetricKind.screenTime to "SCREEN_TIME",
    MetricKind.screenTimeEvening to "SCREEN_TIME_EVENING",
    MetricKind.phoneUnlocks to "PHONE_UNLOCKS",
)
