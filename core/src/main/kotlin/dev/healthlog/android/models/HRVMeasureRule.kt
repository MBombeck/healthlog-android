package dev.healthlog.android.models

/** Which of the two measures of the heart rate variability is shown: the same rule as on the server. */
object HRVMeasureRule {
    /** The one that is preferred comes first. */
    val order: List<MetricKind> = listOf(MetricKind.hrvRMSSD, MetricKind.hrv)

    /** [blocked] holds the ones of a module that is switched off. */
    fun primary(hasReadings: (MetricKind) -> Boolean, blocked: Set<MetricKind> = emptySet()): MetricKind? =
        order.firstOrNull { hasReadings(it) && it !in blocked } ?: order.firstOrNull(hasReadings)

    fun primary(`in`: Map<String, MeasurementAvailabilityDTO.CountSummary>, blocked: Set<MetricKind> = emptySet()): MetricKind? {
        val measures = measures(`in`)
        return primary(hasReadings = { it in measures }, blocked = blocked)
    }

    fun kind(forWire: String): MetricKind? = order.firstOrNull { it.availabilitySummaryKey == forWire }

    fun measures(`in`: Map<String, MeasurementAvailabilityDTO.CountSummary>): List<MetricKind> =
        order.filter { kind -> (kind.availabilitySummaryKey?.let { `in`[it] }?.count ?: 0) > 0 }
}
