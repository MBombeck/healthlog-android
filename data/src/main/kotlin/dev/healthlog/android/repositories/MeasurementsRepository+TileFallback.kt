package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.derive
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.kindSupportsSeries
import dev.healthlog.android.stores.measurementsFromSeriesPoints
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant

/** What a tile of the start page falls back to when the page of all kinds has nothing or too little of its kind: the series, else the own page of the kind. Never the page of all kinds again. */
suspend fun MeasurementsRepository.tileFallbackReadings(kind: MetricKind, days: Int): List<Measurement> =
    if (ChartDetailStore.kindSupportsSeries(kind)) ChartDetailStore.measurementsFromSeriesPoints(series(kind = kind, days = days).points, kind)
    else kind.availabilitySummaryKey?.let { recentKindScoped(it, kind, limit = 400, orPage = false) }.orEmpty()

/** From `MeasurementsRepository+Reads.swift`: the state of one kind, out of a page of all of them. */
internal fun MeasurementsRepository.Companion.deriveState(
    allSamples: List<Measurement>,
    kind: MetricKind,
    rangeDays: Int,
    sourceFilter: MeasurementSource? = null,
    now: Instant = HLClock.now(),
): MetricDataState {
    val perKind = allSamples.filter { it.kind == kind }
    val cutoff = now.addingTimeInterval(-rangeDays * 86_400.0)
    return MetricDataState.derive(
        allSamples = perKind,
        inRange = perKind.filter { it.recordedAt >= cutoff && (sourceFilter == null || it.source == sourceFilter) },
        sourceFilterApplied = sourceFilter != null,
    )
}
