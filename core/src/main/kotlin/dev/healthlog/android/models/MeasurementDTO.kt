package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** A row of the server's table. */
@Serializable(with = MeasurementWireDTO.Serializer::class)
data class MeasurementWireDTO(
    val id: String,
    val userId: String? = null,
    val type: ServerMeasurementType,
    val value: Double,
    /** Said outright, so nothing here guesses: sleep comes in minutes. */
    val unit: String? = null,
    val measuredAt: Instant,
    val notes: String? = null,
    val source: ServerMeasurementSource? = null,
    val glucoseContext: GlucoseContext? = null,
    val externalId: String? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val sleepSplit: SleepNightSplit? = null,
    val appleHealthMirror: Boolean? = null,
    val timeZone: String? = null,
    val origin: ReadingOrigin? = null,
) {
    internal object Serializer : HandWrittenCodable<MeasurementWireDTO>("MeasurementWireDTO") {
        override fun init(c: KeyedDecodingContainer): MeasurementWireDTO {
            val type = c.decode<ServerMeasurementType>("type")
            val source = c.decodeIfPresent<ServerMeasurementSource>("source")
            return MeasurementWireDTO(
                id = c.decode<String>("id"),
                userId = c.decodeIfPresent<String>("userId"),
                type = type,
                value = c.decode<Double>("value"),
                unit = c.decodeIfPresent<String>("unit"),
                measuredAt = c.decodeDate("measuredAt"),
                notes = c.decodeIfPresent<String>("notes"),
                source = source,
                glucoseContext = decodeGlucoseContext(from = c),
                externalId = c.decodeIfPresent<String>("externalId"),
                createdAt = c.decodeDateIfPresent("createdAt"),
                updatedAt = c.decodeDateIfPresent("updatedAt"),
                sleepSplit = if (type == ServerMeasurementType.sleepDuration) SleepNightSplit.of(sleepRowFrom = c) else null,
                appleHealthMirror = decodeAppleHealthMirror(from = c),
                timeZone = decodeReadingZone(from = c),
                origin = decodeOrigin(from = c, source = source),
            )
        }

        /** A word it does not know costs the label, never the row, and none is made up. */
        private fun decodeGlucoseContext(from: KeyedDecodingContainer): GlucoseContext? {
            val literal = tryOrNull { from.decodeIfPresent<String>("glucoseContext") } ?: return null
            GlucoseContext.entries.fromRawValue(literal)?.let { return it }
            HLLog.api.warning("Unknown glucoseContext literal $literal: row kept, context dropped")
            return null
        }
    }

    companion object
}

/** The server's `MeasurementType`. */
@Serializable(with = ServerMeasurementTypeSerializer::class)
enum class ServerMeasurementType(override val rawValue: String) : RawRepresentable {
    weight("WEIGHT"),
    bloodPressureSystolic("BLOOD_PRESSURE_SYS"),
    bloodPressureDiastolic("BLOOD_PRESSURE_DIA"),
    bloodGlucose("BLOOD_GLUCOSE"),
    pulse("PULSE"),
    oxygenSaturation("OXYGEN_SATURATION"),
    bodyFat("BODY_FAT"),
    bodyTemperature("BODY_TEMPERATURE"),
    totalBodyWater("TOTAL_BODY_WATER"),
    boneMass("BONE_MASS"),
    walkingSteadiness("WALKING_STEADINESS"),
    audioExposureEvent("AUDIO_EXPOSURE_EVENT"),
    restingHeartRate("RESTING_HEART_RATE"),
    heartRateVariability("HEART_RATE_VARIABILITY"),
    vo2Max("VO2_MAX"),
    activeEnergyBurned("ACTIVE_ENERGY_BURNED"),
    flightsClimbed("FLIGHTS_CLIMBED"),
    walkingRunningDistance("WALKING_RUNNING_DISTANCE"),
    timeInDaylight("TIME_IN_DAYLIGHT"),
    walkingSpeed("WALKING_SPEED"),
    walkingStepLength("WALKING_STEP_LENGTH"),
    fatFreeMass("FAT_FREE_MASS"),
    leanBodyMass("LEAN_BODY_MASS"),
    muscleMass("MUSCLE_MASS"),
    skinTemperature("SKIN_TEMPERATURE"),
    pulseWaveVelocity("PULSE_WAVE_VELOCITY"),
    vascularAge("VASCULAR_AGE"),
    visceralFat("VISCERAL_FAT"),
    walkingHeartRateAverage("WALKING_HEART_RATE_AVERAGE"),
    fatMass("FAT_MASS"),
    cardioRecovery("CARDIO_RECOVERY"),
    wristTemperature("WRIST_TEMPERATURE"),
    fallCount("FALL_COUNT"),
    sixMinuteWalkDistance("SIX_MINUTE_WALK_DISTANCE"),
    stairAscentSpeed("STAIR_ASCENT_SPEED"),
    stairDescentSpeed("STAIR_DESCENT_SPEED"),
    breathingDisturbances("BREATHING_DISTURBANCES"),
    averageHeartRate("AVERAGE_HEART_RATE"),
    maxHeartRate("MAX_HEART_RATE"),
    sleepDisturbanceCount("SLEEP_DISTURBANCE_COUNT"),
    ansCharge("ANS_CHARGE"),
    cardioLoad("CARDIO_LOAD"),
    sleepScore("SLEEP_SCORE"),
    bodyTemperatureDeviation("BODY_TEMPERATURE_DEVIATION"),
    sleepDuration("SLEEP_DURATION"),
    respiratoryRate("RESPIRATORY_RATE"),
    audioExposureEnvironment("AUDIO_EXPOSURE_ENV"),
    audioExposureHeadphone("AUDIO_EXPOSURE_HEADPHONE"),
    walkingAsymmetry("WALKING_ASYMMETRY"),
    walkingDoubleSupport("WALKING_DOUBLE_SUPPORT"),
    painNRS("PAIN_NRS"),
    gripStrength("GRIP_STRENGTH"),
    waistCircumference("WAIST_CIRCUMFERENCE"),
    waistToHeight("WAIST_TO_HEIGHT"),
    activitySteps("ACTIVITY_STEPS"),
    bodyMassIndex("BODY_MASS_INDEX"),
    phq9Score("PHQ9_SCORE"),
    gad7Score("GAD7_SCORE"),
    who5Score("WHO5_SCORE"),
    sciScore("SCI_SCORE"),
    recoveryScore("RECOVERY_SCORE"),
    stressScore("STRESS_SCORE"),
    strainScore("STRAIN_SCORE"),
    hrvRMSSD("HRV_RMSSD"),
    dayStrain("DAY_STRAIN"),
    workoutStrain("WORKOUT_STRAIN"),
    sleepPerformance("SLEEP_PERFORMANCE"),
    sleepEfficiency("SLEEP_EFFICIENCY"),
    sleepConsistency("SLEEP_CONSISTENCY"),
    sleepNeed("SLEEP_NEED"),
    sleepDebt("SLEEP_DEBT"),
    energyExpenditureKJ("ENERGY_EXPENDITURE_KJ"),
    resilience("RESILIENCE"),
    irregularRhythmNotification("IRREGULAR_RHYTHM_NOTIFICATION"),
    highHeartRateEvent("HIGH_HEART_RATE_EVENT"),
    lowHeartRateEvent("LOW_HEART_RATE_EVENT"),
    walkingSteadinessEvent("WALKING_STEADINESS_EVENT"),
    breathingDisturbanceEvent("BREATHING_DISTURBANCE_EVENT"),
    bodyBattery("BODY_BATTERY"),
    stressLevel("STRESS_LEVEL"),
    trainingReadiness("TRAINING_READINESS"),
    acuteTrainingLoad("ACUTE_TRAINING_LOAD"),
    exerciseMinutes("EXERCISE_MINUTES"),
    standMinutes("STAND_MINUTES"),
    standHours("STAND_HOURS"),
    mindfulMinutes("MINDFUL_MINUTES"),
    stateOfMindValence("STATE_OF_MIND_VALENCE"),
    afibBurden("AFIB_BURDEN"),
    bloodKetones("BLOOD_KETONES"),
    basalEnergyBurned("BASAL_ENERGY_BURNED"),
    indoorCO2("INDOOR_CO2"),
    indoorTemperature("INDOOR_TEMPERATURE"),
    indoorHumidity("INDOOR_HUMIDITY"),
    insulinDelivery("INSULIN_DELIVERY"),
    peakExpiratoryFlow("PEAK_EXPIRATORY_FLOW"),
    fev1("FEV1"),
    fvc("FVC"),
    inhalerUsage("INHALER_USAGE"),
    runningPower("RUNNING_POWER"),
    runningSpeed("RUNNING_SPEED"),
    runningStrideLength("RUNNING_STRIDE_LENGTH"),
    runningVerticalOscillation("RUNNING_VERTICAL_OSCILLATION"),
    runningGroundContactTime("RUNNING_GROUND_CONTACT_TIME"),
    cyclingDistance("CYCLING_DISTANCE"),
    rowingDistance("ROWING_DISTANCE"),
    wheelchairPushes("WHEELCHAIR_PUSHES"),
    wheelchairDistance("WHEELCHAIR_DISTANCE"),
    rowingSpeed("ROWING_SPEED"),
    physicalEffort("PHYSICAL_EFFORT"),
    workoutEffortScore("WORKOUT_EFFORT_SCORE"),
    estimatedWorkoutEffortScore("ESTIMATED_WORKOUT_EFFORT_SCORE"),
    hypertensionEvent("HYPERTENSION_EVENT"),
    lowCardioFitnessEvent("LOW_CARDIO_FITNESS_EVENT"),
    bleedingAfterMenopause("BLEEDING_AFTER_MENOPAUSE"),
    menopausalState("MENOPAUSAL_STATE"),
    extracellularWater("EXTRACELLULAR_WATER"),
    intracellularWater("INTRACELLULAR_WATER"),
    nerveResponseScore("NERVE_RESPONSE_SCORE"),
    moderateActivityMinutes("MODERATE_ACTIVITY_MINUTES"),
    vigorousActivityMinutes("VIGOROUS_ACTIVITY_MINUTES"),
    sleepQualitySelf("SLEEP_QUALITY_SELF"),
    papUsage("PAP_USAGE"),
    papAhi("PAP_AHI"),
    papLeak("PAP_LEAK"),
    papPressure("PAP_PRESSURE"),
    screenTime("SCREEN_TIME"),
    screenTimeEvening("SCREEN_TIME_EVENING"),
    phoneUnlocks("PHONE_UNLOCKS"),

    /** A type newer than this app. Never sent. */
    unknown("__UNKNOWN__"),
    ;

    /** The kind the row becomes. Both halves of a pressure are one. */
    val metricKind: MetricKind
        get() = when (this) {
            weight -> MetricKind.weight
            bloodPressureSystolic -> MetricKind.bloodPressure
            bloodPressureDiastolic -> MetricKind.bloodPressure
            bloodGlucose -> MetricKind.glucose
            pulse -> MetricKind.pulse
            oxygenSaturation -> MetricKind.spo2
            bodyFat -> MetricKind.bodyFat
            bodyTemperature -> MetricKind.bodyTemperature
            totalBodyWater -> MetricKind.bodyWater
            boneMass -> MetricKind.boneMass
            walkingSteadiness -> MetricKind.walkingSteadiness
            audioExposureEvent -> MetricKind.audioExposureEvent
            restingHeartRate -> MetricKind.restingHeartRate
            heartRateVariability -> MetricKind.hrv
            vo2Max -> MetricKind.vo2Max
            activeEnergyBurned -> MetricKind.activeEnergy
            flightsClimbed -> MetricKind.flightsClimbed
            walkingRunningDistance -> MetricKind.distanceWalkingRunning
            timeInDaylight -> MetricKind.timeInDaylight
            walkingSpeed -> MetricKind.walkingSpeed
            walkingStepLength -> MetricKind.walkingStepLength
            fatFreeMass -> MetricKind.fatFreeMass
            leanBodyMass -> MetricKind.leanBodyMass
            muscleMass -> MetricKind.muscleMass
            skinTemperature -> MetricKind.skinTemperature
            pulseWaveVelocity -> MetricKind.pulseWaveVelocity
            vascularAge -> MetricKind.vascularAge
            visceralFat -> MetricKind.visceralFat
            walkingHeartRateAverage -> MetricKind.walkingHeartRate
            fatMass -> MetricKind.fatMass
            cardioRecovery -> MetricKind.cardioRecovery
            wristTemperature -> MetricKind.wristTemperature
            fallCount -> MetricKind.falls
            sixMinuteWalkDistance -> MetricKind.sixMinuteWalk
            stairAscentSpeed -> MetricKind.stairAscentSpeed
            stairDescentSpeed -> MetricKind.stairDescentSpeed
            breathingDisturbances -> MetricKind.breathingDisturbances
            averageHeartRate -> MetricKind.averageHeartRate
            maxHeartRate -> MetricKind.maxHeartRate
            sleepDisturbanceCount -> MetricKind.sleepDisturbanceCount
            ansCharge -> MetricKind.ansCharge
            cardioLoad -> MetricKind.cardioLoad
            sleepScore -> MetricKind.sleepScore
            bodyTemperatureDeviation -> MetricKind.bodyTemperatureDeviation
            sleepDuration -> MetricKind.sleep
            respiratoryRate -> MetricKind.respiratoryRate
            audioExposureEnvironment -> MetricKind.audioExposureEnvironment
            audioExposureHeadphone -> MetricKind.audioExposureHeadphone
            walkingAsymmetry -> MetricKind.walkingAsymmetry
            walkingDoubleSupport -> MetricKind.walkingDoubleSupport
            painNRS -> MetricKind.painNRS
            gripStrength -> MetricKind.gripStrength
            waistCircumference -> MetricKind.waistCircumference
            waistToHeight -> MetricKind.waistToHeight
            activitySteps -> MetricKind.steps
            bodyMassIndex -> MetricKind.bmi
            phq9Score -> MetricKind.phq9Score
            gad7Score -> MetricKind.gad7Score
            who5Score -> MetricKind.who5Score
            sciScore -> MetricKind.sciScore
            recoveryScore -> MetricKind.recoveryScore
            stressScore -> MetricKind.stressScore
            strainScore -> MetricKind.strainScore
            hrvRMSSD -> MetricKind.hrvRMSSD
            dayStrain -> MetricKind.dayStrain
            workoutStrain -> MetricKind.workoutStrain
            sleepPerformance -> MetricKind.sleepPerformance
            sleepEfficiency -> MetricKind.sleepEfficiency
            sleepConsistency -> MetricKind.sleepConsistency
            sleepNeed -> MetricKind.sleepNeed
            sleepDebt -> MetricKind.sleepDebt
            energyExpenditureKJ -> MetricKind.energyExpenditureKJ
            resilience -> MetricKind.resilience
            irregularRhythmNotification -> MetricKind.irregularRhythmNotification
            highHeartRateEvent -> MetricKind.highHeartRateEvent
            lowHeartRateEvent -> MetricKind.lowHeartRateEvent
            walkingSteadinessEvent -> MetricKind.walkingSteadinessEvent
            breathingDisturbanceEvent -> MetricKind.breathingDisturbanceEvent
            bodyBattery -> MetricKind.bodyBattery
            stressLevel -> MetricKind.stressLevel
            trainingReadiness -> MetricKind.trainingReadiness
            acuteTrainingLoad -> MetricKind.acuteTrainingLoad
            exerciseMinutes -> MetricKind.exerciseMinutes
            standMinutes -> MetricKind.standMinutes
            standHours -> MetricKind.standHours
            mindfulMinutes -> MetricKind.mindfulMinutes
            stateOfMindValence -> MetricKind.stateOfMindValence
            afibBurden -> MetricKind.afibBurden
            bloodKetones -> MetricKind.bloodKetones
            basalEnergyBurned -> MetricKind.basalEnergy
            indoorCO2 -> MetricKind.indoorCO2
            indoorTemperature -> MetricKind.indoorTemperature
            indoorHumidity -> MetricKind.indoorHumidity
            insulinDelivery -> MetricKind.insulinDelivery
            peakExpiratoryFlow -> MetricKind.peakExpiratoryFlow
            fev1 -> MetricKind.fev1
            fvc -> MetricKind.fvc
            inhalerUsage -> MetricKind.inhalerUsage
            runningPower -> MetricKind.runningPower
            runningSpeed -> MetricKind.runningSpeed
            runningStrideLength -> MetricKind.runningStrideLength
            runningVerticalOscillation -> MetricKind.runningVerticalOscillation
            runningGroundContactTime -> MetricKind.runningGroundContactTime
            cyclingDistance -> MetricKind.cyclingDistance
            rowingDistance -> MetricKind.rowingDistance
            wheelchairPushes -> MetricKind.wheelchairPushes
            wheelchairDistance -> MetricKind.wheelchairDistance
            rowingSpeed -> MetricKind.rowingSpeed
            physicalEffort -> MetricKind.physicalEffort
            workoutEffortScore -> MetricKind.workoutEffortScore
            estimatedWorkoutEffortScore -> MetricKind.estimatedWorkoutEffortScore
            hypertensionEvent -> MetricKind.hypertensionEvent
            lowCardioFitnessEvent -> MetricKind.lowCardioFitnessEvent
            bleedingAfterMenopause -> MetricKind.bleedingAfterMenopause
            menopausalState -> MetricKind.menopausalState
            extracellularWater -> MetricKind.extracellularWater
            intracellularWater -> MetricKind.intracellularWater
            nerveResponseScore -> MetricKind.nerveResponseScore
            moderateActivityMinutes -> MetricKind.moderateActivityMinutes
            vigorousActivityMinutes -> MetricKind.vigorousActivityMinutes
            sleepQualitySelf -> MetricKind.sleepQualitySelf
            papUsage -> MetricKind.papUsage
            papAhi -> MetricKind.papAhi
            papLeak -> MetricKind.papLeak
            papPressure -> MetricKind.papPressure
            screenTime -> MetricKind.screenTime
            screenTimeEvening -> MetricKind.screenTimeEvening
            phoneUnlocks -> MetricKind.phoneUnlocks
            unknown -> MetricKind.unknown
        }

    companion object
}

// MARK: Domain and wire mapping

/** The reading for the app. Two rows of a pressure are merged by [MeasurementAggregator]. */
fun MeasurementWireDTO.toDomain(): Measurement {
    val domainValue = when (type) {
        ServerMeasurementType.bloodPressureSystolic -> MeasurementValue.BloodPressure(systolic = value, diastolic = 0.0)
        ServerMeasurementType.bloodPressureDiastolic -> MeasurementValue.BloodPressure(systolic = 0.0, diastolic = value)
        ServerMeasurementType.sleepDuration -> MeasurementValue.Scalar(MeasurementWireDTO.sleepHours(from = value, unit = unit))
        ServerMeasurementType.bloodGlucose -> MeasurementValue.Scalar(MeasurementWireDTO.glucoseMgdl(from = value, unit = unit))
        else -> MeasurementValue.Scalar(value)
    }
    return Measurement(
        id = id,
        kind = type.metricKind,
        recordedAt = measuredAt,
        value = domainValue,
        note = notes,
        source = source?.toDomain() ?: MeasurementSource.manual,
        externalUUID = externalId,
        glucoseContext = glucoseContext,
        sleepSplit = sleepSplit,
        appleHealthMirror = appleHealthMirror,
        timeZone = timeZone,
        origin = origin,
    )
}

/** Hours from the unit the row names. Without one, and with one nobody knows, they are minutes. */
internal fun MeasurementWireDTO.Companion.sleepHours(from: Double, unit: String?): Double = when (unit?.lowercase()) {
    "h", "hour", "hours", "hr" -> from
    "minutes", "minute", "min", null -> from / 60.0
    "s", "sec", "secs", "second", "seconds" -> from / 3600.0
    "ms", "millisecond", "milliseconds" -> from / 3_600_000.0
    "ns", "nanosecond", "nanoseconds" -> from / 3_600_000_000_000.0
    else -> {
        HLLog.api.warning("sleepHours: unknown SLEEP_DURATION unit, assuming minutes")
        from / 60.0
    }
}

/**
 * Glucose in mg/dL from the unit the row names. With one nobody knows the
 * number stays as it is: a wrong factor of 18 is worse than a wrong label.
 */
internal fun MeasurementWireDTO.Companion.glucoseMgdl(from: Double, unit: String?): Double {
    val mmolToMgdl = 18.0182
    return when (unit?.lowercase()?.replace(" ", "")) {
        "mg/dl", "mgdl", "mgperdl", null -> from
        "mmol/l", "mmoll", "mmol", "mmolperl" -> from * mmolToMgdl
        else -> {
            HLLog.api.warning("glucoseMgdl: unknown BLOOD_GLUCOSE unit, returning the raw value unscaled")
            from
        }
    }
}

/** One reading as the app sends it. */
@Serializable
data class MeasurementCreateDTO(
    val type: ServerMeasurementType,
    val value: Double,
    val measuredAt: WireDate,
    val notes: String? = null,
    val source: ServerMeasurementSource? = null,
    val glucoseContext: GlucoseContext? = null,
    val externalId: String? = null,
)

/** Two rows of the same moment are one blood pressure. */
object MeasurementAggregator {
    /** Newest first. */
    fun mergeBloodPressure(wires: List<MeasurementWireDTO>): List<Measurement> {
        val systolic = mutableMapOf<Instant, MeasurementWireDTO>()
        val diastolic = mutableMapOf<Instant, MeasurementWireDTO>()
        val others = mutableListOf<Measurement>()
        for (wire in wires) {
            when (wire.type) {
                ServerMeasurementType.bloodPressureSystolic -> systolic[wire.measuredAt] = wire
                ServerMeasurementType.bloodPressureDiastolic -> diastolic[wire.measuredAt] = wire
                else -> others += wire.toDomain()
            }
        }
        val bps = (systolic.keys + diastolic.keys).mapNotNull { date ->
            val sys = systolic[date]
            val dia = diastolic[date]
            if (sys == null || dia == null) return@mapNotNull (sys ?: dia)?.toDomain()
            MeasurementWireDTO.pairedBloodPressure(systolic = sys, diastolic = dia)
        }
        return (others + bps).sortedByDescending { it.recordedAt }
    }
}
