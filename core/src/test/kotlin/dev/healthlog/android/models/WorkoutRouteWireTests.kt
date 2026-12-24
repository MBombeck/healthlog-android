package dev.healthlog.android.models

import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The track of a workout as the server takes it. How it is thinned out and rounded is held against the values of iOS, see BodyDataVectorTest. */
class WorkoutRouteWireTests {
    private val start: Instant = Instant.ofEpochSecond(1_762_340_000)

    private fun fix(index: Int, lat: Double = 51.4812345678, lon: Double = 7.21654321, altitude: Double? = 112.345, speed: Double? = 3.4567) =
        WorkoutRouteLocation(lat + index * 1e-5, lon, altitude, start.plusSeconds(index.toLong()), speed)

    private fun dto(id: String) = WorkoutIngestDTO(sportType = "running", startedAt = start, endedAt = start.plusSeconds(1800), externalId = id)

    private fun route(points: Int) = checkNotNull(WorkoutRouteWire.route(from = (0 until points).map { fix(it) }).route)

    @Test
    fun `a long track is thinned evenly and says so, a short one stays as it is`() {
        val long = WorkoutRouteWire.route(from = (0 until 25_000).map { fix(it) })
        val points = checkNotNull(long.route?.sampleTimestamps)
        assertEquals(20_000 to 25_000, points.size to long.usableCount)
        assertEquals(start to start.plusSeconds(24_999), points.first().t to points.last().t)
        assertTrue(long.wasThinned)
        val short = WorkoutRouteWire.route(from = (0 until 3).map { fix(it) })
        assertEquals(3, short.route?.pointCount)
        assertFalse(short.wasThinned)
    }

    @Test
    fun `rounded, by time, and with the altitude only when every point has one`() {
        val route = checkNotNull(WorkoutRouteWire.route(from = listOf(fix(1), fix(0))).route)
        assertEquals(listOf(7.216543, 51.481235, 112.3), route.geometry.coordinates.first())
        assertEquals(start to 3.46, route.sampleTimestamps?.first()?.let { it.t to it.speedMs })
        val flat = checkNotNull(WorkoutRouteWire.route(from = listOf(fix(0), fix(1, altitude = null))).route)
        assertTrue(flat.geometry.coordinates.all { it.size == 2 })
    }

    @Test
    fun `what cannot be is left out, and a single point is no track`() {
        val fixes = listOf(fix(0, speed = 60.0), fix(1, lat = 95.0), fix(2, lon = Double.NaN), fix(3, speed = null))
        val route = checkNotNull(WorkoutRouteWire.route(from = fixes).route)
        assertEquals(2, route.pointCount)
        assertTrue(route.sampleTimestamps.orEmpty().all { it.speedMs == null })
        assertNull(WorkoutRouteWire.route(from = listOf(fix(0))).route)
        assertNull(WorkoutRouteWire.route(from = emptyList()).route)
    }

    @Test
    fun `the body has the shape of the server, and no word about a track that is not there`() {
        val track = checkNotNull(WorkoutRouteWire.route(from = listOf(fix(0), fix(1, speed = null))).route)
        val sent = Json.parseToJsonElement(encodeJSON(WorkoutBatchPayload(listOf(dto("w-1").withRoute(track)))).decodeToString())
        val wire = sent.jsonObject.getValue("workouts").jsonArray.single().jsonObject.getValue("route").jsonObject
        assertEquals(JsonPrimitive("LineString"), wire.getValue("geometry").jsonObject["type"])
        assertEquals(2, wire.getValue("geometry").jsonObject.getValue("coordinates").jsonArray.size)
        val points = wire.getValue("sampleTimestamps").jsonArray.map { it.jsonObject }
        assertEquals(JsonPrimitive("2025-11-05T10:53:20Z"), points.first()["t"])
        assertEquals("3.46", points.first()["speedMs"].toString())
        assertFalse("speedMs" in points.last())
        assertTrue(points.none { "hr" in it })
        assertFalse("route" in encodeJSON(WorkoutBatchPayload(listOf(dto("w-1")))).decodeToString())
    }

    @Test
    fun `what was sent is read back on the page of the workout`() {
        val track = route(points = 4)
        val read = decodeJSON<WorkoutRouteDTO>(encodeJSON(track))
        assertEquals(track.geometry.coordinates, read.geometry.coordinates)
        assertEquals(4, read.sampleTimestamps?.size)
        assertEquals(3.46, read.samples?.first()?.speedMs)
    }

    @Test
    fun `a request closes at the number of points, and a long track goes with none beside it`() {
        val short = route(points = 100)
        val dtos = listOf(dto("a").withRoute(short), dto("b").withRoute(route(points = 20_000)), dto("c"), dto("d").withRoute(short))
        val chunks = WorkoutIngestDTO.uploadChunks(dtos)
        assertEquals(listOf(listOf("a"), listOf("b", "c"), listOf("d")), chunks.map { chunk -> chunk.map { it.externalId } })
        assertTrue(chunks.all { chunk -> chunk.sumOf { it.route?.pointCount ?: 0 } <= WorkoutIngestDTO.maxRoutePointsPerBatch })
        assertEquals(listOf(100, 50), WorkoutIngestDTO.uploadChunks((0 until 150).map { dto("p$it") }).map { it.size })
        assertEquals(listOf(10, 2), WorkoutIngestDTO.uploadChunks((0 until 12).map { dto("r$it").withRoute(short) }).map { it.size })
    }
}

// Left out: outboxPayloadFrom141. The rows for workouts in the outbox come with the sync module.
