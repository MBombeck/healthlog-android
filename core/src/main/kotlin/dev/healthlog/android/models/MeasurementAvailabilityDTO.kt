package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** How many readings each type has, and the mean of the last 30 days. */
@Serializable
data class MeasurementAvailabilityDTO(val summaries: Map<String, CountSummary>) {
    @Serializable
    data class CountSummary(val count: Int? = null, val avg30: Double? = null)
}
