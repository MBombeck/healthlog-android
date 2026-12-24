package dev.healthlog.android.services.personalrecords

import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.series
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.PersonalRecordsSparklineProvider
import dev.healthlog.android.stores.PersonalRecordsSparklineSnapshot
import dev.healthlog.android.stores.kindSupportsSeries
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

class PersonalRecordsSparklineProviderLive(
    private val measurementsRepo: MeasurementsRepository,
    private val windowDays: Int = 30,
) : PersonalRecordsSparklineProvider {
    override suspend fun sparkline(`for`: MetricKind, endingAt: Instant): PersonalRecordsSparklineSnapshot {
        if (!ChartDetailStore.kindSupportsSeries(`for`)) return PersonalRecordsSparklineSnapshot.empty
        val series = tryOrNull { measurementsRepo.series(kind = `for`, days = maxOf(windowDays, 90)) } ?: return PersonalRecordsSparklineSnapshot.empty
        return slice(series, endingAt = endingAt, windowDays = windowDays)
    }

    companion object {
        /** The days before the record up to its moment, the oldest first. */
        fun slice(series: MeasurementSeries, endingAt: Instant, windowDays: Int): PersonalRecordsSparklineSnapshot {
            val from = Calendar.current.dateByAddingDays(-windowDays, to = endingAt)
            val values = series.points.filter { it.at in from..endingAt }.sortedBy { it.at }.map { it.value }
            if (values.isEmpty()) return PersonalRecordsSparklineSnapshot.empty
            // The last of several equal ones, as `max(by:)` finds it.
            val peak = values.indices.reduce { best, next -> if (values[next] >= values[best]) next else best }
            return PersonalRecordsSparklineSnapshot(values = values, peakIndex = peak)
        }
    }
}
