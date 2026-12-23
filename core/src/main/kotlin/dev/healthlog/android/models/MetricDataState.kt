package dev.healthlog.android.models

import java.time.Instant

/** What is known about one kind in one window. Tile, chart and list all read it from here. */
sealed interface MetricDataState {
    /** Nothing was asked yet. */
    data object Unknown : MetricDataState
    data object Loading : MetricDataState
    data class Empty(val reason: EmptyReason) : MetricDataState

    /** [samples] is everything in the window. */
    data class Ready(val latest: Measurement, val samples: List<Measurement>) : MetricDataState

    companion object
}

sealed interface EmptyReason {
    data object NoData : EmptyReason

    /** There are readings, none of them in the window. */
    data class OutsideRange(val latestAt: Instant) : EmptyReason

    /** The chosen source has none. */
    data object SourceFiltered : EmptyReason
}

val MetricDataState.hasValue: Boolean
    get() = this is MetricDataState.Ready

val MetricDataState.latestMeasurement: Measurement?
    get() = (this as? MetricDataState.Ready)?.latest

val MetricDataState.sampleCount: Int
    get() = (this as? MetricDataState.Ready)?.samples?.size ?: 0

val MetricDataState.isOutsideRange: Boolean
    get() = (this as? MetricDataState.Empty)?.reason is EmptyReason.OutsideRange

/** No empty state is shown while it is. */
val MetricDataState.isPending: Boolean
    get() = this is MetricDataState.Unknown || this is MetricDataState.Loading

fun MetricDataState.Companion.derive(
    allSamples: List<Measurement>,
    inRange: List<Measurement>,
    sourceFilterApplied: Boolean,
): MetricDataState {
    inRange.filter { it.isDisplayableLatest }.lastMaxByOrNull { it.recordedAt }?.let {
        return MetricDataState.Ready(latest = it, samples = inRange)
    }
    if (sourceFilterApplied && allSamples.isNotEmpty()) return MetricDataState.Empty(EmptyReason.SourceFiltered)
    allSamples.filter { it.isDisplayableLatest }.lastMaxByOrNull { it.recordedAt }?.let {
        return MetricDataState.Empty(EmptyReason.OutsideRange(latestAt = it.recordedAt))
    }
    return MetricDataState.Empty(EmptyReason.NoData)
}

/** Swift's `max(by:)` keeps the last of equal ones, Kotlin's `maxByOrNull` the first. */
internal inline fun <T, R : Comparable<R>> List<T>.lastMaxByOrNull(selector: (T) -> R): T? {
    var best: T? = null
    for (element in this) {
        val held = best
        if (held == null || selector(element) >= selector(held)) best = element
    }
    return best
}
