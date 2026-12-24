package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

/**
 * One entry per kind. Weight has no verdict here: which way is progress depends
 * on the person's own target and is the server's to say.
 */
val MetricKindDescriptor.Companion.catalog: Map<MetricKind, MetricKindDescriptor>
    get() = entries

private val entries: Map<MetricKind, MetricKindDescriptor> by lazy {
    listOf(
        MetricKindDescriptor(
            MetricKind.weight, "scalemass", title = "Weight", unitLabel = "kg", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Log your first weigh-in",
        ),
        MetricKindDescriptor(
            MetricKind.bloodPressure, "waveform.path.ecg", title = "Blood pressure", unitLabel = "mmHg", TrendPolarity.lowerIsBetter,
            TileRenderHint.dualValue, supportsDrillDown = true, FormatStyle.bloodPressureCompound, emptyStateCopy = "Log a blood pressure reading",
        ),
        MetricKindDescriptor(
            MetricKind.pulse, "heart.fill", title = "Pulse", unitLabel = "bpm", TrendPolarity.lowerIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Synced from Apple Watch",
        ),
        MetricKindDescriptor(
            MetricKind.glucose, "drop.fill", title = "Blood glucose", unitLabel = "mg/dL", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Log your blood glucose",
        ),
        MetricKindDescriptor(
            MetricKind.bodyFat, "figure.stand", title = "Body fat", unitLabel = "%", TrendPolarity.lowerIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Log your body fat",
        ),
        MetricKindDescriptor(
            MetricKind.bodyTemperature, "thermometer.medium", title = "Body temperature", unitLabel = "°C", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Measured as needed",
        ),
        MetricKindDescriptor(
            MetricKind.spo2, "lungs.fill", title = "Oxygen saturation", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured via Apple Watch", titleCompact = "SpO₂",
        ),
        MetricKindDescriptor(
            MetricKind.bodyWater, "humidity.fill", title = "Total body water", unitLabel = "kg", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale", titleCompact = "Body water",
        ),
        MetricKindDescriptor(
            MetricKind.boneMass, "figure", title = "Bone mass", unitLabel = "kg", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale",
        ),
        MetricKindDescriptor(
            MetricKind.sleep, "moon.zzz.fill", title = "Sleep", unitLabel = "h", TrendPolarity.neutral,
            TileRenderHint.sleepDuration, supportsDrillDown = true, FormatStyle.durationHM, emptyStateCopy = "Wear your Apple Watch at night",
        ),
        MetricKindDescriptor(
            MetricKind.steps, "figure.walk", title = "Steps", unitLabel = "Steps", TrendPolarity.higherIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Enable Steps in the Health app",
        ),
        MetricKindDescriptor(
            MetricKind.restingHeartRate, "heart.circle.fill", title = "Resting heart rate", unitLabel = "bpm", TrendPolarity.lowerIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured via Apple Watch",
        ),
        MetricKindDescriptor(
            MetricKind.hrv, "waveform.path.ecg.rectangle", title = "measurements.typeHeartRateVariability", unitLabel = "ms", TrendPolarity.higherIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured via Apple Watch",
        ),
        MetricKindDescriptor(
            MetricKind.vo2Max, "lungs.fill", title = "measurements.typeVo2Max", unitLabel = "mL/kg·min", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Cardio fitness needs an outdoor workout", titleCompact = "VO₂ max",
        ),
        MetricKindDescriptor(
            MetricKind.walkingSpeed, "figure.walk.motion", title = "Walking speed", unitLabel = "m/s", TrendPolarity.higherIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "Captured while walking with iPhone",
        ),
        MetricKindDescriptor(
            MetricKind.walkingAsymmetry, "figure.walk.diamond", title = "Walking asymmetry", unitLabel = "%", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Captured while walking with iPhone", titleCompact = "Asymmetry",
        ),
        MetricKindDescriptor(
            MetricKind.walkingStepLength, "ruler", title = "Step length", unitLabel = "m", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "Captured while walking with iPhone",
        ),
        MetricKindDescriptor(
            MetricKind.bmi, "figure.arms.open", title = "measurements.typeBodyMassIndex", unitLabel = "kg/m²", TrendPolarity.neutral,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Derived from weight and height",
        ),
        MetricKindDescriptor(
            MetricKind.walkingDoubleSupport, "figure.walk.motion", title = "Walking double support", unitLabel = "%", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Captured while walking with iPhone", titleCompact = "Double support",
        ),
        MetricKindDescriptor(
            MetricKind.walkingSteadiness, "figure.walk.motion", title = "Walking steadiness", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Captured while walking with iPhone", titleCompact = "Steadiness",
        ),
        MetricKindDescriptor(
            MetricKind.respiratoryRate, "lungs.fill", title = "Respiratory rate", unitLabel = "br/min", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured by Apple Watch during sleep", titleCompact = "Breathing",
        ),
        MetricKindDescriptor(
            MetricKind.audioExposureEnvironment, "speaker.wave.2.fill", title = "Environmental sound level", unitLabel = "dBA", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured via Apple Watch", titleCompact = "Environment",
        ),
        MetricKindDescriptor(
            MetricKind.audioExposureHeadphone, "headphones", title = "Headphone level", unitLabel = "dBA", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured while listening with headphones", titleCompact = "Headphones",
        ),
        MetricKindDescriptor(
            MetricKind.activeEnergy, "flame.fill", title = "Active energy", unitLabel = "kcal", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Move to fill your activity ring", titleCompact = "Energy",
        ),
        MetricKindDescriptor(
            MetricKind.flightsClimbed, "figure.stairs", title = "Flights climbed", unitLabel = "Flights", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Take the stairs to record flights", titleCompact = "Flights",
        ),
        MetricKindDescriptor(
            MetricKind.distanceWalkingRunning, "figure.walk", title = "Walking + running distance", unitLabel = "m", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Walk or run to record distance", titleCompact = "Distance",
        ),
        MetricKindDescriptor(
            MetricKind.timeInDaylight, "sun.max.fill", title = "Time in daylight", unitLabel = "min", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Spend time outdoors in daylight", titleCompact = "Daylight",
        ),
        MetricKindDescriptor(
            MetricKind.fatFreeMass, "figure", title = "Fat-free mass", unitLabel = "kg", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale", titleCompact = "Fat-free",
        ),
        MetricKindDescriptor(
            MetricKind.leanBodyMass, "figure.arms.open", title = "Lean body mass", unitLabel = "kg", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale", titleCompact = "Lean mass",
        ),
        MetricKindDescriptor(
            MetricKind.muscleMass, "figure.strengthtraining.functional", title = "Muscle mass", unitLabel = "kg", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale", titleCompact = "Muscle",
        ),
        MetricKindDescriptor(
            MetricKind.skinTemperature, "thermometer.medium", title = "Skin temperature", unitLabel = "°C", TrendPolarity.neutral, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Captured by a wrist-temperature sensor", titleCompact = "Skin temp",
        ),
        MetricKindDescriptor(
            MetricKind.pulseWaveVelocity, "waveform.path", title = "Pulse-wave velocity", unitLabel = "m/s", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Measured by your smart scale", titleCompact = "PWV",
        ),
        MetricKindDescriptor(
            MetricKind.vascularAge, "heart.text.square", title = "Vascular age", unitLabel = "years", TrendPolarity.lowerIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Measured by your smart scale",
        ),
        MetricKindDescriptor(
            MetricKind.visceralFat, "figure.stand", title = "Visceral fat", unitLabel = "rating", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Measured by your smart scale", titleCompact = "Visceral",
        ),
        MetricKindDescriptor(
            MetricKind.walkingHeartRate, "heart.fill", title = "Walking heart rate", unitLabel = "bpm", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Captured via Apple Watch", titleCompact = "Walking HR",
        ),
        MetricKindDescriptor(
            MetricKind.fatMass, "scalemass", title = "Fat mass", unitLabel = "kg", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
            supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Weigh in with your smart scale", titleCompact = "Fat mass",
        ),
        MetricKindDescriptor(
            MetricKind.mood, "face.smiling", title = "Mood", unitLabel = "", TrendPolarity.higherIsBetter,
            TileRenderHint.scalar, supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Log how you're feeling",
        ),
    ).plus(additiveV1100Descriptors + sourceFixedV1171Descriptors + v125ClinicalDescriptors + auditB4Descriptors + garminDescriptors + readOnlyTypeDescriptors + server144Descriptors + serverHealthTypeDescriptors + server151Descriptors + b3DecoderDescriptors)
        .associateBy { it.kind }
}

/** Always answers. A kind without an entry gets a neutral form, so no caller has to deal with a missing one. */
fun MetricKindDescriptor.Companion.descriptor(kind: MetricKind): MetricKindDescriptor = catalog[kind] ?: MetricKindDescriptor(
    kind,
    "questionmark.circle",
    title = "Unknown metric",
    unitLabel = "",
    TrendPolarity.neutral,
    TileRenderHint.scalar,
    supportsDrillDown = false,
    FormatStyle.decimal1,
    emptyStateCopy = "No data yet",
)
