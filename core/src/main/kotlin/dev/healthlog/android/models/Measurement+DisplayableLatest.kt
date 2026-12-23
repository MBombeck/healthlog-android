package dev.healthlog.android.models

/** A pressure with a zero half is half a reading. It is never shown as the latest one. */
val MeasurementValue.isDisplayableBloodPressure: Boolean
    get() = this !is MeasurementValue.BloodPressure || (systolic > 0 && diastolic > 0)

val Measurement.isDisplayableLatest: Boolean
    get() = value.isDisplayableBloodPressure
