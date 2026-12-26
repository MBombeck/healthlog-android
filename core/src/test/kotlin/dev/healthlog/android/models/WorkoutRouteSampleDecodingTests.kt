package dev.healthlog.android.models

import dev.healthlog.android.util.decodeJSON
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `route.sampleTimestamps` holds a bare moment per point in older tracks, else an object. One that cannot be read must not cost the page of the workout. */
class WorkoutRouteSampleDecodingTests {
    private fun detail(route: String, extra: String = ""): WorkoutListEntryDTO = decodeJSON(
        """{"id":"w-1","sportType":"running","startedAt":"2026-10-30T07:00:00Z","endedAt":"2026-10-30T07:30:00Z",
            "durationSec":1800,"source":"IMPORT","externalId":null,"canonicalId":"w-1","route":$route$extra}""".encodeToByteArray(),
    )

    private val threePoints = """{"type":"LineString","coordinates":[[2.0,1.0],[2.01,1.001,80],[2.02,1.002]]}"""

    @Test
    fun `points with speed and heart rate are read completely`() {
        val route = checkNotNull(
            detail(
                """{"geometry":$threePoints,"sampleTimestamps":[{"t":"2026-10-30T07:00:00Z","speedMs":2.9,"hr":131},
                    {"t":"2026-10-30T07:00:05Z","speedMs":3.1},{"t":"2026-10-30T07:00:10.250Z","hr":140}]}""",
            ).route,
        )
        assertEquals(3, route.geometry.coordinates.size)
        assertEquals(listOf(2.9, 3.1, null), route.samples?.map { it.speedMs })
        assertEquals(listOf(131.0, null, 140.0), route.samples?.map { it.hr })
        assertEquals(Instant.parse("2026-10-30T07:00:00Z"), route.sampleTimestamps?.first())
    }

    @Test
    fun `a mixed list keeps every point that can be read, and a broken one costs only itself`() {
        val samples = checkNotNull(
            detail(
                """{"geometry":$threePoints,"sampleTimestamps":["2026-10-30T07:00:00Z",{"t":"2026-10-30T07:00:05Z","speedMs":3.1,"hr":140},
                    {"speedMs":3.0},null,42,"not a date",{"t":"2026-10-30T07:00:15Z","hr":"high"}]}""",
            ).route?.samples,
        )
        // An unreadable heart rate drops the value, not the point.
        assertEquals(listOf(null, 140.0, null), samples.map { it.hr })
    }

    @Test
    fun `a broken coordinate costs only that coordinate`() {
        val route = checkNotNull(detail("""{"geometry":{"type":"LineString","coordinates":[[2.0,1.0],null,[2.01],["x","y"],[2.02,1.002,90]]},"sampleTimestamps":null}""").route)
        assertEquals(listOf(listOf(2.0, 1.0), listOf(2.02, 1.002, 90.0)), route.geometry.coordinates)
        assertNull(route.samples)
        assertNull(route.sampleTimestamps)
    }

    @Test
    fun `bare moments are still read`() {
        val route = checkNotNull(detail("""{"geometry":$threePoints,"sampleTimestamps":["2026-10-30T07:00:00Z","2026-10-30T07:00:05Z","2026-10-30T07:00:10Z"]}""").route)
        assertEquals(3, route.sampleTimestamps?.size)
        assertTrue(route.samples.orEmpty().all { it.speedMs == null && it.hr == null })
    }

    @Test
    fun `a curve with rows that are none skips them and still ends`() {
        val workout = detail("null", extra = ""","samples":{"sampleCount":3,"samples":["oops",{"t":"2026-10-30T07:00:00Z","hr":120},7]}""")
        assertNull(workout.route)
        assertEquals(1, workout.samples?.samples?.size)
    }

    @Test
    fun `a track made here has its moments`() {
        val date = Instant.ofEpochSecond(1_793_000_000)
        val route = WorkoutRouteDTO(WorkoutRouteDTO.Geometry("LineString", listOf(listOf(2.0, 1.0))), listOf(WorkoutRoutePoint(date)))
        assertEquals(listOf(date), route.sampleTimestamps)
    }
}
