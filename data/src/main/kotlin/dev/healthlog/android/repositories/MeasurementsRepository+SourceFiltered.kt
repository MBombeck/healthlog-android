package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.isCumulative

/** The newest readings of one kind from one source. Null is every source. */
suspend fun MeasurementsRepository.recent(kind: MetricKind, limit: Int = 400, source: MeasurementSource?): List<Measurement> {
    if (source == null) return recent(kind, limit)
    if (kind == MetricKind.bloodPressure) return recentBloodPressurePairScoped(limit, sourceEq = source)
    val typeKey = kind.availabilitySummaryKey
    if (typeKey != null) return recentKindScoped(typeKey, kind, limit, groupByDay = kind.isCumulative, sourceEq = source)
    return recent(limit).filter { it.kind == kind && it.source == source }
}
