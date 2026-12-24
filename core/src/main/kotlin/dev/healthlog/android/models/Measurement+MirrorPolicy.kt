package dev.healthlog.android.models

// Which readings of the server may be written into the health store of the
// phone. One rule for the newest page and for the walk through the history.

/**
 * What a person entered or brought along. What a provider owns, and what came
 * out of the health store itself, is never written back. A source nobody has
 * decided about stays out.
 */
val MeasurementSource.isServerMirrorEligible: Boolean
    get() = this in MeasurementSource.serverMirrorEligible

val MeasurementSource.Companion.serverMirrorEligible: List<MeasurementSource>
    get() = listOf(MeasurementSource.withings, MeasurementSource.import_, MeasurementSource.manual)

/** From this version on the server says it for each row, and filters by it. */
val Measurement.Companion.appleHealthMirrorMinimumServerVersion: String
    get() = "1.46.0"

/** What the server says wins. Without a word from it the source decides. */
val Measurement.isServerMirrorAllowed: Boolean
    get() = source != MeasurementSource.appleHealth && (appleHealthMirror ?: source.isServerMirrorEligible)

/** Every id a copy of this row may carry. Of a blood pressure also that of the diastolic half. */
val Measurement.serverMirrorLinkageIDs: List<String>
    get() = listOfNotNull(id, bloodPressureDiastolicId?.takeIf { it.isNotEmpty() && it != id })

/** The kinds a health store takes. */
val MetricKind.Companion.serverMirrorWritableKinds: Set<MetricKind>
    get() = setOf(
        MetricKind.weight, MetricKind.bloodPressure, MetricKind.glucose, MetricKind.pulse, MetricKind.bodyFat, MetricKind.bodyTemperature,
        MetricKind.spo2, MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.vo2Max, MetricKind.bmi, MetricKind.waistCircumference,
    )
