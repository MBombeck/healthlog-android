package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.stores.WorkoutsStore
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The workouts, one of them, and what stays usable when a read fails. */
class WorkoutsRepositoryTests : StoreTest() {
    private fun workout(id: String, sport: String = "running", source: String = "APPLE_HEALTH", more: String = "") =
        """{"id":"$id","sportType":"$sport","startedAt":"2026-05-15T07:00:00Z","endedAt":null,"durationSec":1800,"distanceM":5000,
         "activeEnergyKcal":320,"avgHr":155,"maxHr":172,"source":"$source","externalId":null$more}"""

    private fun list(vararg rows: String, dropped: Int = 0) =
        Answer.data("""{"workouts":[${rows.joinToString()}],"meta":{"total":${rows.size},"limit":50,"offset":0,"droppedDuplicates":$dropped}}""")

    // MARK: - The contract

    @Test
    fun `the list with what the server left out, and a sport of another provider`() = onMain {
        server.answer = { list(workout("w1"), workout("w-whoop", sport = "whoop_sport_1", source = "WHOOP"), dropped = 2) }
        val page = WorkoutsRepository(world.api).list()
        assertEquals(listOf("w1", "w-whoop"), page.workouts.map { it.id })
        assertEquals(listOf("running", "whoop_sport_1"), page.workouts.map { it.sportType })
        assertEquals(listOf("APPLE_HEALTH", "WHOOP"), page.workouts.map { it.source })
        assertEquals(1800, page.workouts.first().durationSec)
        assertEquals(2, page.meta.droppedDuplicates)
        server.answer = { list() }
        val none = WorkoutsRepository(world.api).list()
        assertEquals(0 to 0, none.workouts.size to none.meta.total)
    }

    @Test
    fun `one workout with everything, and one with next to nothing`() = onMain {
        val rich = ""","minHr":98,"stepCount":5800,"elevationM":12.5,"pauseDurationSec":0,"canonicalId":"w-rich",
         "route":{"geometry":{"type":"LineString","coordinates":[[11.0,49.0],[11.01,49.01,123.4]]},
         "sampleTimestamps":["2026-05-12T08:00:00Z","2026-05-12T08:01:00Z"]}"""
        server.answer = { Answer.data(workout("w-rich", more = rich)) }
        val full = WorkoutsRepository(world.api).workout(id = "w-rich")
        assertEquals("GET /api/workouts/w-rich", server.asked.single())
        assertEquals(98.0, full.minHr)
        assertEquals(5800, full.stepCount)
        assertEquals(12.5, full.elevationM)
        assertEquals("w-rich", full.canonicalId)
        val route = checkNotNull(full.route)
        assertEquals("LineString", route.geometry.type)
        assertEquals(listOf(listOf(11.0, 49.0), listOf(11.01, 49.01, 123.4)), route.geometry.coordinates)
        assertEquals(2, route.sampleTimestamps?.size)

        server.answer = { Answer.data(workout("w-min", sport = "yoga", more = ""","canonicalId":"w-min","route":null""")) }
        val bare = WorkoutsRepository(world.api).workout(id = "w-min")
        assertNull(bare.minHr)
        assertNull(bare.stepCount)
        assertNull(bare.elevationM)
        assertNull(bare.route)
    }

    // MARK: - What is held

    @Test
    fun `what was read is fresh for a while, stands in for a failure, and goes with the account`() = onMain {
        var now = Instant.parse("2026-05-15T08:00:00Z")
        val repo = WorkoutsRepository(world.api, cacheTTL = 60.0, clock = { now })
        server.answer = { if (it.url.encodedPath == "/api/workouts") list(workout("w1")) else Answer.data(workout("w1")) }
        repeat(2) {
            repo.list()
            repo.workout(id = "w1")
        }
        assertEquals(2, server.requests.size)

        now = now.plusSeconds(120)
        server.answer = { Answer(500) }
        assertEquals(listOf("w1"), repo.list().workouts.map { it.id })
        assertEquals("w1", repo.workout(id = "w1").id)

        server.answer = { if (it.url.encodedPath == "/api/workouts") list() else Answer.data(workout("w1")) }
        server.requests.clear()
        repo.invalidateCache()
        repo.list()
        repo.workout(id = "w1")
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `the store shows what the repository read`() = onMain {
        server.answer = { list(workout("w3", source = "WITHINGS")) }
        val store = WorkoutsStore(WorkoutsRepository(world.api))
        store.load()
        assertEquals(listOf("w3"), store.workouts.map { it.id })
        assertEquals(1, store.meta?.total)
        assertNull(store.error)
    }
}

// Left out: uploadFailureWithoutDurableQueueIsHonest. The upload of workouts comes with the sync module.
