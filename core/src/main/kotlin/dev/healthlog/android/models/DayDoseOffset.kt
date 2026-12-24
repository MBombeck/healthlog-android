package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** How far a symptom stood from the dose of that day. */
@Serializable
data class DayDoseOffset(
    val intakeId: String,
    /** The name of the medication. */
    val title: String,
    /** After the dose above zero, before it below. */
    val minutes: Int,
)
