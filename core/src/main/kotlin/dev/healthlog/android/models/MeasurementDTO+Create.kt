package dev.healthlog.android.models

/**
 * One row for the server, two for a blood pressure. Empty for a kind nobody can
 * enter by hand: those come from the health store and take another way.
 */
fun Measurement.toCreateDTOs(): List<MeasurementCreateDTO> {
    val reading = value
    fun row(type: ServerMeasurementType, value: Double, notes: String? = note, context: GlucoseContext? = null) = MeasurementCreateDTO(
        type = type, value = value, measuredAt = recordedAt, notes = notes, source = source.wire, glucoseContext = context, externalId = externalUUID,
    )
    if (reading is MeasurementValue.BloodPressure) {
        if (kind != MetricKind.bloodPressure) return emptyList()
        return listOf(
            row(ServerMeasurementType.bloodPressureSystolic, reading.systolic),
            // The note stands on the systolic row alone.
            row(ServerMeasurementType.bloodPressureDiastolic, reading.diastolic, notes = null),
        )
    }
    val v = reading.primaryComponent
    // The server refuses a glucose reading without a context. One that has none goes as "random".
    if (kind == MetricKind.glucose) return listOf(row(ServerMeasurementType.bloodGlucose, v, context = glucoseContext ?: GlucoseContext.random))
    return listOfNotNull(enterableTypes[kind]?.let { row(it, v) })
}

private val enterableTypes: Map<MetricKind, ServerMeasurementType> = mapOf(
    MetricKind.weight to ServerMeasurementType.weight,
    MetricKind.pulse to ServerMeasurementType.pulse,
    MetricKind.spo2 to ServerMeasurementType.oxygenSaturation,
    MetricKind.bodyFat to ServerMeasurementType.bodyFat,
    MetricKind.bodyTemperature to ServerMeasurementType.bodyTemperature,
    MetricKind.bodyWater to ServerMeasurementType.totalBodyWater,
    MetricKind.boneMass to ServerMeasurementType.boneMass,
    MetricKind.restingHeartRate to ServerMeasurementType.restingHeartRate,
    MetricKind.hrv to ServerMeasurementType.heartRateVariability,
    MetricKind.vo2Max to ServerMeasurementType.vo2Max,
    MetricKind.respiratoryRate to ServerMeasurementType.respiratoryRate,
    MetricKind.painNRS to ServerMeasurementType.painNRS,
    MetricKind.gripStrength to ServerMeasurementType.gripStrength,
    MetricKind.waistCircumference to ServerMeasurementType.waistCircumference,
)
