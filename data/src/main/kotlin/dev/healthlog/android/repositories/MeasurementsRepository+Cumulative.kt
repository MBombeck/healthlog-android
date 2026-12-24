package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind

/**
 * Steps from the series of the server, one row for each day. As single readings
 * they come in dozens a day, and a list of the newest 400 would end after a few
 * weeks.
 */
internal suspend fun MeasurementsRepository.recentCumulative(kind: MetricKind, limit: Int): List<Measurement> =
    MeasurementsRepository.measurements(fromCumulative = series(kind = kind, days = MeasurementsRepository.seriesDays(forLimit = limit)), kind = kind)

/** The days of a cumulative series as readings. */
internal fun MeasurementsRepository.Companion.measurements(fromCumulative: MeasurementSeries, kind: MetricKind): List<Measurement> =
    fromCumulative.points.map { point ->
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
            source = MeasurementSource.appleHealth,
        )
    }

/** How far back a list of that length reaches. At least a year. */
internal fun MeasurementsRepository.Companion.seriesDays(forLimit: Int): Int = if (forLimit >= 2000) 3650 else maxOf(365, forLimit)
