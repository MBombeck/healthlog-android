package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * A workout of the health store on its way to `POST /api/workouts/batch`.
 * [samples] is left out when there is no curve: the server refuses an empty
 * list, and with it the whole batch. [route] is left out until the person has
 * switched the sending of routes on.
 */
@Serializable
data class WorkoutIngestDTO(
    val sportType: String,
    val startedAt: WireDate,
    val endedAt: WireDate,
    val totalEnergyKcal: Double? = null,
    val totalDistanceM: Double? = null,
    val avgHeartRate: Int? = null,
    val maxHeartRate: Int? = null,
    val minHeartRate: Int? = null,
    val stepCount: Int? = null,
    /** Metres climbed. */
    val elevationM: Double? = null,
    /** While the session stood still. */
    val pauseDurationSec: Int? = null,
    val source: String = "APPLE_HEALTH",
    /** The id in the health store. The same one again is a duplicate and no second row. */
    val externalId: String? = null,
    val samples: List<Sample>? = null,
    val route: Route? = null,
    /** The zones of the health store. Set only while the server lists [WorkoutHeartRateZones.capability]; left out otherwise. */
    val heartRateZones: WorkoutHeartRateZones? = null,
) {
    @Serializable
    data class Sample(val t: WireDate, val hr: Int? = null)

    /** The track as the server takes it. */
    @Serializable
    data class Route(
        val geometry: Geometry,
        /** One for each position. */
        val sampleTimestamps: List<Point>? = null,
    ) {
        @Serializable
        data class Geometry(
            /** Longitude, latitude, and the altitude if every point has one. */
            val coordinates: List<List<Double>>,
            val type: String = "LineString",
        )

        /** The heart rate goes with [WorkoutIngestDTO.samples], which does not depend on the route. */
        @Serializable
        data class Point(val t: WireDate, val speedMs: Double? = null)

        val pointCount: Int
            get() = geometry.coordinates.size
    }

    companion object {
        /** The limits of the server. */
        const val maxWorkoutsPerBatch = 100

        /** With a curve. A hundred of them would be larger than a request may be. */
        const val maxWorkoutsPerSeriesBatch = 10
        const val maxSamplesPerWorkout = 30_000
        const val maxRoutePoints = 20_000
        const val maxRoutePointsPerBatch = 20_000
    }
}

@Serializable
data class WorkoutBatchPayload(val workouts: List<WorkoutIngestDTO>)

/** What became of each workout. A list of results that cannot be read leaves the sums usable. */
@Serializable(with = WorkoutBatchResponseDTO.Serializer::class)
data class WorkoutBatchResponseDTO(val processed: Int, val inserted: Int, val duplicates: Int, val entries: List<Entry> = emptyList()) {
    @Serializable
    data class Entry(val index: Int, val status: Status, val reason: String? = null)

    /** Open: a word this app does not know passes through as it is. */
    @JvmInline
    @Serializable
    value class Status(val rawValue: String) {
        companion object {
            val inserted = Status("inserted")
            val duplicate = Status("duplicate")
            val skipped = Status("skipped")

            /** The curve was added to a workout that had none. */
            val enriched = Status("enriched")
        }
    }

    internal object Serializer : HandWrittenCodable<WorkoutBatchResponseDTO>("WorkoutBatchResponseDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutBatchResponseDTO(
            processed = c.decode<Int>("processed"),
            inserted = c.decode<Int>("inserted"),
            duplicates = c.decode<Int>("duplicates"),
            entries = tryOrNull { c.decodeIfPresent<List<Entry>>("entries") }.orEmpty(),
        )
    }
}

/** The server answered, and yet not every workout is stored. Counts only: a reason may name what must not be logged. */
class WorkoutBatchAcceptanceError(
    val postedCount: Int,
    val acceptedCount: Int,
    val rejectedCount: Int,
    val missingCount: Int,
    val duplicateIndexCount: Int,
    val outOfRangeIndexCount: Int,
) : Exception(
    "workout batch not fully accepted (posted=$postedCount, accepted=$acceptedCount, rejected=$rejectedCount, " +
        "missing=$missingCount, duplicateIndices=$duplicateIndexCount, outOfRangeIndices=$outOfRangeIndexCount)",
)

/** Whether every workout of a batch is settled. By the index of each entry and never by the order of the answer. */
object WorkoutBatchAcceptance {
    /** The person deleted it, and the server remembers that. Final: the batch leaves the outbox. */
    const val deletedInHealthLogReason = "deleted_in_healthlog"

    fun isSettled(entry: WorkoutBatchResponseDTO.Entry): Boolean = when (entry.status) {
        WorkoutBatchResponseDTO.Status.inserted, WorkoutBatchResponseDTO.Status.duplicate, WorkoutBatchResponseDTO.Status.enriched -> true
        WorkoutBatchResponseDTO.Status.skipped -> entry.reason == deletedInHealthLogReason
        else -> false
    }

    @Throws(WorkoutBatchAcceptanceError::class)
    fun validate(postedCount: Int, response: WorkoutBatchResponseDTO) {
        val expectedCount = maxOf(0, postedCount)
        val seen = mutableSetOf<Int>()
        var acceptedCount = 0
        var rejectedCount = 0
        var duplicateIndexCount = 0
        var outOfRangeIndexCount = 0
        for (entry in response.entries) {
            when {
                entry.index !in 0 until expectedCount -> outOfRangeIndexCount += 1
                !seen.add(entry.index) -> duplicateIndexCount += 1
                isSettled(entry) -> acceptedCount += 1
                else -> rejectedCount += 1
            }
        }
        val missingCount = expectedCount - seen.size
        if (rejectedCount == 0 && missingCount == 0 && duplicateIndexCount == 0 && outOfRangeIndexCount == 0) return
        throw WorkoutBatchAcceptanceError(
            postedCount = expectedCount,
            acceptedCount = acceptedCount,
            rejectedCount = rejectedCount,
            missingCount = missingCount,
            duplicateIndexCount = duplicateIndexCount,
            outOfRangeIndexCount = outOfRangeIndexCount,
        )
    }
}

// omitted: description: the message of the exception
// omitted: followed: joins the answers of a batch sent in halves; the health sync of this app halves its own batches (RefusalBrake in :core-sync)
