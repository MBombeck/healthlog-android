package dev.healthlog.android.models

/**
 * The one rule for which measure of the heart rate variability a surface
 * shows, the same as the server's. RMSSD and SDNN share a unit and nothing
 * else, so no figure combines them. With any RMSSD reading, ever, RMSSD is the
 * variability of the account; SDNN only stands in when there is none.
 *
 * From 1.51 the server sends its decision (`hrvMeasure`), which then counts.
 */
object HRVMeasureRule {
    /** In the order a surface prefers them. */
    val order: List<MetricKind> = listOf(MetricKind.hrvRMSSD, MetricKind.hrv)

    /**
     * The first measure with readings, null with neither. [blocked] are the
     * measures of an area that is off: one of them stands in only when no other
     * one has readings.
     */
    fun primary(hasReadings: (MetricKind) -> Boolean, blocked: Set<MetricKind> = emptySet()): MetricKind? =
        order.firstOrNull { hasReadings(it) && it !in blocked } ?: order.firstOrNull(hasReadings)

    fun primary(`in`: Map<String, MeasurementAvailabilityDTO.CountSummary>, blocked: Set<MetricKind> = emptySet()): MetricKind? =
        primary(hasReadings = { it in measures(`in`) }, blocked = blocked)

    /** Null for any other name of the server. */
    fun kind(forWire: String): MetricKind? = order.firstOrNull { it.availabilitySummaryKey == forWire }

    /** Those with at least one reading. */
    fun measures(`in`: Map<String, MeasurementAvailabilityDTO.CountSummary>): List<MetricKind> =
        order.filter { kind -> (kind.availabilitySummaryKey?.let { `in`[it] }?.count ?: 0) > 0 }
}
