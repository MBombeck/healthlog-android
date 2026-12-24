package dev.healthlog.android.models

import dev.healthlog.android.util.rounded
import java.time.Instant

/** The same workout with a track, or without one. */
fun WorkoutIngestDTO.withRoute(route: WorkoutIngestDTO.Route?): WorkoutIngestDTO = copy(route = route)

/** What goes into one request. A single workout always fits, because every track is thinned out first. */
fun WorkoutIngestDTO.Companion.uploadChunks(dtos: List<WorkoutIngestDTO>): List<List<WorkoutIngestDTO>> {
    val cap = if (dtos.any { it.samples != null || it.route != null }) maxWorkoutsPerSeriesBatch else maxWorkoutsPerBatch
    val chunks = mutableListOf<List<WorkoutIngestDTO>>()
    var current = mutableListOf<WorkoutIngestDTO>()
    var points = 0
    for (dto in dtos) {
        val routePoints = dto.route?.pointCount ?: 0
        if (current.isNotEmpty() && (current.size >= cap || points + routePoints > maxRoutePointsPerBatch)) {
            chunks += current
            current = mutableListOf()
            points = 0
        }
        current += dto
        points += routePoints
    }
    if (current.isNotEmpty()) chunks += current
    return chunks
}

/** A fix as the health store has it. */
data class WorkoutRouteLocation(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    val timestamp: Instant,
    /** Metres per second. */
    val speed: Double?,
)

/** From the fixes to the track, by the rules of the server. */
object WorkoutRouteWire {
    data class Result(
        val route: WorkoutIngestDTO.Route?,
        /** Before thinning. */
        val usableCount: Int,
    ) {
        val wasThinned: Boolean
            get() = route != null && route.pointCount < usableCount
    }

    /**
     * In the order of time, thinned evenly to what the server takes, and
     * rounded to what a receiver can tell apart. The altitude is sent only if
     * every point has one. A single point is no track.
     */
    fun route(from: List<WorkoutRouteLocation>): Result {
        val usable = from.filter(::isUsable).sortedBy { it.timestamp }
        val kept = thinIndices(count = usable.size, max = WorkoutIngestDTO.maxRoutePoints).map { usable[it] }
        if (kept.size < 2) return Result(route = null, usableCount = usable.size)
        val withAltitude = kept.all { it.altitude != null }
        val coordinates = kept.map { fix ->
            listOfNotNull(round(fix.longitude, 1e6), round(fix.latitude, 1e6), fix.altitude?.takeIf { withAltitude }?.let { round(it, 10.0) })
        }
        val points = kept.map { WorkoutIngestDTO.Route.Point(t = it.timestamp, speedMs = it.speed?.let(::wireSpeed)) }
        return Result(
            route = WorkoutIngestDTO.Route(geometry = WorkoutIngestDTO.Route.Geometry(coordinates), sampleTimestamps = points),
            usableCount = usable.size,
        )
    }

    /** Evenly, and always with the first and the last. */
    fun thinIndices(count: Int, max: Int): List<Int> {
        if (count <= max) return (0 until maxOf(0, count)).toList()
        if (max <= 1) return listOf(0)
        val step = (count - 1).toDouble() / (max - 1).toDouble()
        return (0 until max).map { (it * step).rounded().toInt() }
    }

    private fun isUsable(fix: WorkoutRouteLocation): Boolean =
        fix.latitude.isFinite() && fix.longitude.isFinite() && fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0

    /** The server takes 0 to 50. Anything else is left out and not cut off. */
    private fun wireSpeed(speed: Double): Double? = if (speed.isFinite() && speed in 0.0..50.0) round(speed, 100.0) else null

    private fun round(value: Double, scale: Double): Double = (value * scale).rounded() / scale
}

// omitted: Route, Geometry, Point, type, maxRoutePoints, maxRoutePointsPerBatch: stand in WorkoutIngestDTO.kt, where Kotlin wants nested types
