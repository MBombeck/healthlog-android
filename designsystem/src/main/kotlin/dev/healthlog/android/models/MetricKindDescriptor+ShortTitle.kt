package dev.healthlog.android.models

import dev.healthlog.android.util.localized

/**
 * The short form of a metric's name for slots of one line: a tile, a pill of
 * the strip, the head of a metric's page, a measurement row. It is the web's
 * own key; a language without a short form carries the full name there. Running
 * text and the screen reader keep [MetricKindDescriptor.title].
 */
val MetricKindDescriptor.shortTitle: String
    get() = MetricKindDescriptor.shortTitles[kind]?.let { localized(it) } ?: title

// omitted: shortTitleText: write shortTitle and speak title where it is shown

internal val MetricKindDescriptor.Companion.shortTitles: Map<MetricKind, String>
    get() = shortKeys

private val shortKeys: Map<MetricKind, String> = mapOf(
    MetricKind.acuteTrainingLoad to "measurements.shortTypeAcuteTrainingLoad",
    MetricKind.audioExposureEnvironment to "measurements.shortTypeAudioExposureEnv",
    MetricKind.audioExposureEvent to "measurements.shortTypeAudioExposureEvent",
    MetricKind.audioExposureHeadphone to "measurements.shortTypeAudioExposureHeadphone",
    MetricKind.averageHeartRate to "measurements.shortTypeAverageHeartRate",
    MetricKind.bodyTemperatureDeviation to "measurements.shortTypeBodyTemperatureDeviation",
    MetricKind.bodyWater to "measurements.shortTypeTotalBodyWater",
    MetricKind.breathingDisturbanceEvent to "measurements.shortTypeBreathingDisturbanceEvent",
    MetricKind.cardioRecovery to "measurements.shortTypeCardioRecovery",
    MetricKind.cyclingDistance to "measurements.shortTypeCyclingDistance",
    MetricKind.distanceWalkingRunning to "measurements.shortTypeWalkingRunningDistance",
    MetricKind.estimatedWorkoutEffortScore to "measurements.shortTypeEstimatedWorkoutEffortScore",
    MetricKind.highHeartRateEvent to "measurements.shortTypeHighHeartRateEvent",
    MetricKind.hypertensionEvent to "measurements.shortTypeHypertensionEvent",
    MetricKind.indoorHumidity to "measurements.shortTypeIndoorHumidity",
    MetricKind.insulinDelivery to "measurements.shortTypeInsulinDelivery",
    MetricKind.irregularRhythmNotification to "measurements.shortTypeIrregularRhythmNotification",
    MetricKind.leanBodyMass to "measurements.shortTypeLeanBodyMass",
    MetricKind.lowCardioFitnessEvent to "measurements.shortTypeLowCardioFitnessEvent",
    MetricKind.lowHeartRateEvent to "measurements.shortTypeLowHeartRateEvent",
    MetricKind.maxHeartRate to "measurements.shortTypeMaxHeartRate",
    MetricKind.mindfulMinutes to "measurements.shortTypeMindfulMinutes",
    MetricKind.peakExpiratoryFlow to "measurements.shortTypePeakExpiratoryFlow",
    MetricKind.physicalEffort to "measurements.shortTypePhysicalEffort",
    MetricKind.respiratoryRate to "measurements.shortTypeRespiratoryRate",
    MetricKind.runningGroundContactTime to "measurements.shortTypeRunningGroundContactTime",
    MetricKind.runningStrideLength to "measurements.shortTypeRunningStrideLength",
    MetricKind.runningVerticalOscillation to "measurements.shortTypeRunningVerticalOscillation",
    MetricKind.sixMinuteWalk to "measurements.shortTypeSixMinuteWalkDistance",
    MetricKind.skinTemperature to "measurements.shortTypeSkinTemperature",
    MetricKind.sleepNeed to "measurements.shortTypeSleepNeed",
    MetricKind.stairAscentSpeed to "measurements.shortTypeStairAscentSpeed",
    MetricKind.timeInDaylight to "measurements.shortTypeTimeInDaylight",
    MetricKind.waistCircumference to "measurements.shortTypeWaistCircumference",
    MetricKind.waistToHeight to "measurements.shortTypeWaistToHeight",
    MetricKind.walkingDoubleSupport to "measurements.shortTypeWalkingDoubleSupport",
    MetricKind.walkingHeartRate to "measurements.shortTypeWalkingHeartRateAverage",
    MetricKind.walkingSpeed to "measurements.shortTypeWalkingSpeed",
    MetricKind.walkingSteadinessEvent to "measurements.shortTypeWalkingSteadinessEvent",
    MetricKind.who5Score to "measurements.shortTypeWho5Score",
    MetricKind.workoutEffortScore to "measurements.shortTypeWorkoutEffortScore",
    MetricKind.wristTemperature to "measurements.shortTypeWristTemperature",
    MetricKind.hrv to "measurements.shortTypeHeartRateVariability",
    MetricKind.bmi to "measurements.shortTypeBodyMassIndex",
    MetricKind.hrvRMSSD to "measurements.shortTypeHrvRmssd",
    MetricKind.sciScore to "measurements.shortTypeSciScore",
    MetricKind.afibBurden to "measurements.shortTypeAfibBurden",
)

/** The localized short form for a one-line slot ([shortTitle]). */
val MetricKind.shortDisplayName: String get() = descriptor.shortTitle
