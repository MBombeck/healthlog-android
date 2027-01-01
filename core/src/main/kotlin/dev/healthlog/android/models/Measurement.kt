package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** What is measured. The raw value is the server's name for the series. */
@Serializable(with = MetricKind.Serializer::class)
enum class MetricKind(override val rawValue: String) : RawRepresentable {
    weight("weight"),
    bloodPressure("bloodPressure"),
    pulse("pulse"),
    glucose("glucose"),
    bodyFat("bodyFat"),

    /** The server has no series for it. */
    bodyTemperature("bodyTemperature"),
    spo2("oxygenSaturation"),
    bodyWater("totalBodyWater"),
    boneMass("boneMass"),
    sleep("sleep"),
    steps("steps"),
    restingHeartRate("restingHeartRate"),

    /** SDNN, in milliseconds. */
    hrv("heartRateVariability"),
    vo2Max("vo2Max"),
    walkingSpeed("walkingSpeed"),
    walkingAsymmetry("walkingAsymmetryPercentage"),
    walkingStepLength("walkingStepLength"),
    bmi("bodyMassIndex"),
    walkingDoubleSupport("walkingDoubleSupportPercentage"),
    walkingSteadiness("appleWalkingSteadiness"),
    respiratoryRate("respiratoryRate"),
    audioExposureEnvironment("environmentalAudioExposure"),
    audioExposureHeadphone("headphoneAudioExposure"),
    activeEnergy("activeEnergyBurned"),
    flightsClimbed("flightsClimbed"),
    distanceWalkingRunning("distanceWalkingRunning"),
    timeInDaylight("timeInDaylight"),
    fatFreeMass("fatFreeMass"),
    leanBodyMass("leanBodyMass"),
    muscleMass("muscleMass"),
    skinTemperature("skinTemperature"),
    pulseWaveVelocity("pulseWaveVelocity"),
    vascularAge("vascularAge"),
    visceralFat("visceralFat"),
    walkingHeartRate("walkingHeartRateAverage"),
    fatMass("fatMass"),
    falls("fallCount"),
    sixMinuteWalk("sixMinuteWalkTestDistance"),
    stairAscentSpeed("stairAscentSpeed"),
    stairDescentSpeed("stairDescentSpeed"),
    breathingDisturbances("breathingDisturbances"),
    cardioRecovery("cardioRecovery"),
    wristTemperature("wristTemperature"),
    averageHeartRate("averageHeartRate"),
    maxHeartRate("maxHeartRate"),
    sleepDisturbanceCount("sleepDisturbanceCount"),
    ansCharge("ansCharge"),
    cardioLoad("cardioLoad"),

    /** 0 to 100, not the length of [sleep]. */
    sleepScore("sleepScore"),

    /** The nightly offset from the own baseline, with a sign. No body temperature. */
    bodyTemperatureDeviation("bodyTemperatureDeviation"),
    painNRS("painNRS"),
    gripStrength("gripStrength"),
    waistCircumference("waistCircumference"),
    waistToHeight("waistToHeight"),
    phq9Score("phq9Score"),
    gad7Score("gad7Score"),
    who5Score("who5Score"),
    sciScore("sciScore"),
    recoveryScore("recoveryScore"),
    stressScore("stressScore"),

    /** 0 to 100, computed. [dayStrain] is the native 0 to 21. */
    strainScore("strainScore"),

    /** Another statistic than [hrv], never in one chart with it. */
    hrvRMSSD("hrvRMSSD"),
    dayStrain("dayStrain"),
    workoutStrain("workoutStrain"),
    sleepPerformance("sleepPerformance"),
    sleepEfficiency("sleepEfficiency"),
    sleepConsistency("sleepConsistency"),

    /** Minutes, unlike [sleep]. */
    sleepNeed("sleepNeed"),

    /** Minutes. What a device reports for one main sleep; it shows under all values only. */
    sleepDebt("sleepDebt"),

    /** Kilojoules on the wire; [activeEnergy] is in kilocalories. */
    energyExpenditureKJ("energyExpenditureKJ"),
    resilience("resilience"),
    irregularRhythmNotification("irregularRhythmNotification"),
    highHeartRateEvent("highHeartRateEvent"),
    lowHeartRateEvent("lowHeartRateEvent"),
    walkingSteadinessEvent("walkingSteadinessEvent"),
    breathingDisturbanceEvent("breathingDisturbanceEvent"),
    audioExposureEvent("audioExposureEvent"),
    bodyBattery("bodyBattery"),
    stressLevel("stressLevel"),
    trainingReadiness("trainingReadiness"),
    acuteTrainingLoad("acuteTrainingLoad"),
    exerciseMinutes("exerciseMinutes"),
    standMinutes("standMinutes"),
    standHours("standHours"),
    mindfulMinutes("mindfulMinutes"),
    stateOfMindValence("stateOfMindValence"),
    afibBurden("afibBurden"),
    bloodKetones("bloodKetones"),
    basalEnergy("basalEnergy"),
    indoorCO2("indoorCO2"),
    indoorTemperature("indoorTemperature"),
    indoorHumidity("indoorHumidity"),
    insulinDelivery("insulinDelivery"),
    peakExpiratoryFlow("peakExpiratoryFlow"),
    fev1("fev1"),
    fvc("fvc"),
    inhalerUsage("inhalerUsage"),
    runningPower("runningPower"),
    runningSpeed("runningSpeed"),
    runningStrideLength("runningStrideLength"),
    runningVerticalOscillation("runningVerticalOscillation"),
    runningGroundContactTime("runningGroundContactTime"),
    cyclingDistance("cyclingDistance"),
    rowingDistance("rowingDistance"),
    rowingSpeed("rowingSpeed"),
    wheelchairPushes("wheelchairPushes"),
    wheelchairDistance("wheelchairDistance"),
    physicalEffort("physicalEffort"),
    workoutEffortScore("workoutEffortScore"),
    estimatedWorkoutEffortScore("estimatedWorkoutEffortScore"),
    hypertensionEvent("hypertensionEvent"),
    lowCardioFitnessEvent("lowCardioFitnessEvent"),
    bleedingAfterMenopause("bleedingAfterMenopause"),
    menopausalState("menopausalState"),

    // Server 1.51: the Body Scan of Withings and the intensity minutes of Garmin, both a day total.
    extracellularWater("extracellularWater"),
    intracellularWater("intracellularWater"),

    /** 0 to 100. */
    nerveResponseScore("nerveResponseScore"),
    moderateActivityMinutes("moderateActivityMinutes"),
    vigorousActivityMinutes("vigorousActivityMinutes"),

    /** The person's own rating of a night, 1 very poor to 5 very good. */
    sleepQualitySelf("sleepQualitySelf"),

    /** What a sleep apnea device says of a night, one value each. A night without a row is unknown, never one without the mask. */
    papUsage("papUsage"),

    /** The index the device counts itself, events an hour. */
    papAhi("papAhi"),
    papLeak("papLeak"),
    papPressure("papPressure"),

    /** One value a day, from the Android phone of the person. */
    screenTime("screenTime"),

    /** After 21:00. */
    screenTimeEvening("screenTimeEvening"),
    phoneUnlocks("phoneUnlocks"),

    /** Only on the start page. No measurement, no row on the wire. */
    mood("mood"),

    /** A type newer than this app. The row is shown, nothing is computed from it and nobody can choose it. */
    unknown("unknown"),
    ;

    val id: String
        get() = rawValue

    val isUnknown: Boolean
        get() = this == unknown

    /** Events whose value is always 1: only that and when it happened means anything. */
    val isCategoricalEvent: Boolean
        get() = when (this) {
            irregularRhythmNotification, highHeartRateEvent, lowHeartRateEvent,
            walkingSteadinessEvent, breathingDisturbanceEvent, audioExposureEvent,
            -> true
            else -> false
        }

    /** The unit the server stores. */
    val unit: String
        get() = when (this) {
            weight, bodyWater, boneMass, fatFreeMass, leanBodyMass, muscleMass, fatMass, gripStrength, extracellularWater, intracellularWater -> "kg"
            bloodPressure -> "mmHg"
            pulse, restingHeartRate, walkingHeartRate, cardioRecovery, averageHeartRate, maxHeartRate -> "bpm"
            glucose -> "mg/dL"
            bodyFat, spo2, walkingAsymmetry, walkingDoubleSupport, walkingSteadiness, sleepPerformance, sleepEfficiency,
            sleepConsistency, afibBurden, indoorHumidity,
            -> "%"
            bodyTemperature, skinTemperature, wristTemperature, bodyTemperatureDeviation, indoorTemperature -> "°C"
            sleep, standHours -> "h"
            steps, flightsClimbed, visceralFat, falls, breathingDisturbances, sleepDisturbanceCount, ansCharge, cardioLoad,
            sleepScore, painNRS, waistToHeight, phq9Score, gad7Score, who5Score, sciScore, recoveryScore, stressScore,
            strainScore, dayStrain, workoutStrain, resilience, irregularRhythmNotification, highHeartRateEvent,
            lowHeartRateEvent, walkingSteadinessEvent, breathingDisturbanceEvent, audioExposureEvent, mood, bodyBattery,
            stressLevel, trainingReadiness, acuteTrainingLoad, stateOfMindValence, workoutEffortScore,
            estimatedWorkoutEffortScore, hypertensionEvent, lowCardioFitnessEvent, bleedingAfterMenopause, menopausalState,
            nerveResponseScore, sleepQualitySelf, phoneUnlocks, wheelchairPushes, unknown,
            -> ""
            hrv, hrvRMSSD, runningGroundContactTime -> "ms"
            vo2Max -> "mL/kg·min"
            walkingSpeed, pulseWaveVelocity, stairAscentSpeed, stairDescentSpeed, runningSpeed, rowingSpeed -> "m/s"
            walkingStepLength, distanceWalkingRunning, sixMinuteWalk, runningStrideLength, cyclingDistance, rowingDistance, wheelchairDistance -> "m"
            bmi -> "kg/m²"
            respiratoryRate -> "br/min"
            audioExposureEnvironment, audioExposureHeadphone -> "dBA"
            activeEnergy, basalEnergy -> "kcal"
            timeInDaylight, sleepNeed, sleepDebt, exerciseMinutes, standMinutes, mindfulMinutes, moderateActivityMinutes,
            vigorousActivityMinutes, papUsage, screenTime, screenTimeEvening,
            -> "min"
            vascularAge -> "years"
            waistCircumference, runningVerticalOscillation -> "cm"
            energyExpenditureKJ -> "kJ"
            bloodKetones -> "mmol/L"
            indoorCO2 -> "ppm"
            insulinDelivery -> localized("measurements.unit.insulinUnits")
            peakExpiratoryFlow, papLeak -> "L/min"
            papAhi -> "/h"
            papPressure -> "cmH2O"
            fev1, fvc -> "L"
            inhalerUsage -> localized("measurements.unit.puffs")
            runningPower -> "W"
            physicalEffort -> "kcal/kg/h"
        }

    /** As strict as Swift: a kind nobody knows is an error. Where the server may send one, the reader maps it first. */
    internal object Serializer : KSerializer<MetricKind> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.MetricKind", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): MetricKind = decoder.decodeString().let {
            entries.fromRawValue(it) ?: throw SerializationException("Unknown metric kind $it")
        }

        override fun serialize(encoder: Encoder, value: MetricKind) = encoder.encodeString(value.rawValue)
    }

    companion object {
        /** Every kind that has a name. For lists to choose from. */
        val selectableCases: List<MetricKind>
            get() = entries.filter { !it.isUnknown }
    }
}
// omitted: displayName: reads the descriptor, an extension beside it in designsystem

/** One reading. A blood pressure is two rows on the server and one here. */
@Serializable
data class Measurement(
    /** Of a blood pressure the systolic row. */
    val id: String,
    val kind: MetricKind,
    val recordedAt: WireDate,
    val value: MeasurementValue,
    val note: String? = null,
    val source: MeasurementSource = MeasurementSource.manual,
    val externalUUID: String? = null,
    /** The diastolic row, when both halves were there. An edit then writes both. */
    val bloodPressureDiastolicId: String? = null,
    /** Null is a regular state, also for glucose. Never guess one. */
    val glucoseContext: GlucoseContext? = null,
    val sleepSplit: SleepNightSplit? = null,
    val appleHealthMirror: Boolean? = null,
    /** The zone it was taken in, null for the account's. */
    val timeZone: String? = null,
    /** The app, the device and the way of recording behind a relayed reading, null when the server names none. */
    val origin: ReadingOrigin? = null,
) {
    /** The server owns the row and refuses a new value, so the list offers none. */
    val isServerDerivedReadOnly: Boolean
        get() {
            if (isSyntheticServerRow) return true
            return when (source) {
                MeasurementSource.computed, MeasurementSource.strava, MeasurementSource.oura, MeasurementSource.polar,
                MeasurementSource.nightscout, MeasurementSource.healthConnect, MeasurementSource.garmin,
                MeasurementSource.telegram, MeasurementSource.mcp,
                -> true
                MeasurementSource.manual, MeasurementSource.appleHealth, MeasurementSource.external, MeasurementSource.withings,
                MeasurementSource.whoop, MeasurementSource.fitbit, MeasurementSource.googleHealth, MeasurementSource.import_,
                -> false
                // One it cannot name is the server's until shown otherwise.
                MeasurementSource.unknown -> true
            }
        }

    companion object
}

@Serializable(with = MeasurementValue.Serializer::class)
sealed interface MeasurementValue {
    data class Scalar(val value: Double) : MeasurementValue

    data class BloodPressure(val systolic: Double, val diastolic: Double) : MeasurementValue

    /** The systolic half of a pressure. */
    val primaryComponent: Double
        get() = when (this) {
            is Scalar -> value
            is BloodPressure -> systolic
        }

    object Serializer : HandWrittenCodable<MeasurementValue>("MeasurementValue") {
        override fun init(c: KeyedDecodingContainer): MeasurementValue {
            val systolic = c.decodeIfPresent<Double>("systolic")
            val diastolic = c.decodeIfPresent<Double>("diastolic")
            if (systolic != null && diastolic != null) return BloodPressure(systolic = systolic, diastolic = diastolic)
            c.decodeIfPresent<Double>("scalar")?.let { return Scalar(it) }
            throw SerializationException("MeasurementValue must encode either scalar or systolic+diastolic")
        }

        override fun encode(value: MeasurementValue, c: KeyedEncodingContainer) = when (value) {
            is Scalar -> c.encode(value.value, "scalar")
            is BloodPressure -> {
                c.encode(value.systolic, "systolic")
                c.encode(value.diastolic, "diastolic")
            }
        }
    }
}

/** Where a reading comes from. */
@Serializable(with = MeasurementSource.Serializer::class)
enum class MeasurementSource(override val rawValue: String) : RawRepresentable {
    manual("manual"),
    appleHealth("appleHealth"),
    withings("withings"),
    whoop("whoop"),
    fitbit("fitbit"),
    googleHealth("googleHealth"),
    computed("computed"),
    strava("strava"),
    oura("oura"),
    polar("polar"),
    nightscout("nightscout"),
    healthConnect("healthConnect"),
    garmin("garmin"),
    telegram("telegram"),
    mcp("mcp"),
    `external`("external"),
    import_("import"),
    unknown("unknown"),
    ;

    internal object Serializer : KSerializer<MeasurementSource> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.MeasurementSource", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): MeasurementSource = decoder.decodeString().let {
            entries.fromRawValue(it) ?: throw SerializationException("Unknown measurement source $it")
        }

        override fun serialize(encoder: Encoder, value: MeasurementSource) = encoder.encodeString(value.rawValue)
    }

    companion object
}
