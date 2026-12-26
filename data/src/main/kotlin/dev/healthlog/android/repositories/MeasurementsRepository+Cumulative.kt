package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerMeasurementSource
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.util.fromRawValue

/**
 * Steps from the series of the server, one row for each day. As single readings
 * they come in dozens a day, and a list of the newest 400 would end after a few
 * weeks.
 */
internal suspend fun MeasurementsRepository.recentCumulative(kind: MetricKind, limit: Int): List<Measurement> =
    MeasurementsRepository.measurements(fromCumulative = series(kind = kind, days = MeasurementsRepository.seriesDays(forLimit = limit)), kind = kind)

/** The days of a cumulative series as readings. With `dayTotals` each names the source its day is counted from. */
internal fun MeasurementsRepository.Companion.measurements(fromCumulative: MeasurementSeries, kind: MetricKind): List<Measurement> {
    val sources = fromCumulative.dayTotals.orEmpty().associate { it.rowID to it.source }
    return fromCumulative.points.map { point ->
        val secondary = point.secondary
        Measurement(
            id = point.id,
            kind = kind,
            recordedAt = point.at,
            value = if (secondary != null) {
                MeasurementValue.BloodPressure(systolic = point.value, diastolic = secondary)
            } else {
                MeasurementValue.Scalar(point.value)
            },
            source = sources[point.id]?.let { (ServerMeasurementSource.entries.fromRawValue(it) ?: ServerMeasurementSource.unknown).toDomain() } ?: MeasurementSource.appleHealth,
        )
    }
}

/** How far back a list of that length reaches. At least a year. */
internal fun MeasurementsRepository.Companion.seriesDays(forLimit: Int): Int = if (forLimit >= 2000) 3650 else maxOf(365, forLimit)
