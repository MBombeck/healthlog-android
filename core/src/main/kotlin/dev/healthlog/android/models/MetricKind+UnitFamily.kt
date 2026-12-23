package dev.healthlog.android.models

// From `MetricKindDescriptor+Sugar.swift`. The rest of that file needs the
// descriptor and lives beside it in designsystem.

/** The kinds that are converted together. `energy` and `strainScale` are nobody's choice, they read the same for every account. */
enum class UnitFamily {
    weight,
    bloodPressure,
    glucose,
    temperature,
    temperatureDeviation,
    circumference,
    distance,
    speed,
    energy,
    strainScale,
}

/** Null for a kind with one unit only. */
val MetricKind.unitFamily: UnitFamily?
    get() = when (this) {
        MetricKind.weight, MetricKind.bodyWater, MetricKind.boneMass, MetricKind.fatMass, MetricKind.fatFreeMass,
        MetricKind.leanBodyMass, MetricKind.muscleMass, MetricKind.gripStrength,
        -> UnitFamily.weight
        MetricKind.bloodPressure -> UnitFamily.bloodPressure
        MetricKind.glucose -> UnitFamily.glucose
        MetricKind.bodyTemperature, MetricKind.skinTemperature, MetricKind.wristTemperature, MetricKind.indoorTemperature ->
            UnitFamily.temperature
        MetricKind.bodyTemperatureDeviation -> UnitFamily.temperatureDeviation
        MetricKind.waistCircumference -> UnitFamily.circumference
        MetricKind.distanceWalkingRunning -> UnitFamily.distance
        MetricKind.walkingSpeed -> UnitFamily.speed
        MetricKind.energyExpenditureKJ -> UnitFamily.energy
        MetricKind.dayStrain, MetricKind.workoutStrain -> UnitFamily.strainScale
        else -> null
    }
