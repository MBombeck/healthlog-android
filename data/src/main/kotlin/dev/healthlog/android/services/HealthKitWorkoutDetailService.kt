package dev.healthlog.android.services

import dev.healthlog.android.util.timeIntervalSinceReferenceDate
import java.time.Instant

data class WorkoutHRSample(val timestamp: Instant, val bpm: Double) {
    val id: Double
        get() = timestamp.timeIntervalSinceReferenceDate
}

/** The curve of the heart rate as the health store of the phone has it. The sync module answers. */
interface HealthKitWorkoutDetailServicing {
    /** In the order of time. Empty when nothing may be read or there is nothing. Never fails. */
    suspend fun heartRateSeries(from: Instant, to: Instant): List<WorkoutHRSample>
}

// omitted: HealthKitHeartRateQueryResult, HealthKitHeartRateQueryDriving, LiveHealthKitHeartRateQueryDriver, HealthKitWorkoutDetailService, WorkoutHeartRateSeriesSyncServicing: reading Health Connect comes with the sync module
// omitted: WorkoutHeartRateSeriesFailure, WorkoutHeartRateSeriesOutcome, heartRateSeriesOutcome, cancelled, failed, invalidWindow, query, samples, start, stop, unavailable: parts of that reading
