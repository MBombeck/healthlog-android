package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.illness.IllnessDerivedStatus
import dev.healthlog.android.repositories.IllnessRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `IllnessStoreTests.swift`: what the journal keeps of each answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IllnessStoreTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private val undo = UndoCoordinator()

    private fun episode(id: String, resolvedAt: String? = null, lifecycle: String = "ACUTE") =
        """{"id":"$id","label":"Ep $id","type":"INFECTION","lifecycle":"$lifecycle","onsetAt":"2026-06-01T08:00:00.000Z","resolvedAt":${resolvedAt?.let { "\"$it\"" }},"parentConditionId":null,"note":null,"createdAt":"2026-06-01T08:00:00.000Z","updatedAt":"2026-06-01T08:00:00.000Z"}"""

    private fun dayLogs(vararg rows: String) = Answer.data("""{"dayLogs":[${rows.joinToString(",")}],"meta":{"total":${rows.size},"limit":200,"offset":0}}""")

    private fun dayLog(id: String, date: String, impact: Int) =
        """{"id":"$id","episodeId":"a","date":"$date","functionalImpact":$impact,"feverC":null,"symptoms":[],"note":null,"updatedAt":"${date}T20:00:00.000Z"}"""

    /** Runs [body] with a store of these episodes; [other] answers what is not the list. */
    private fun onStore(vararg rows: String, other: (method: String, path: String) -> Answer? = { _, _ -> null }, body: suspend (IllnessStore) -> Unit) {
        server.answer = { request -> other(request.method, request.url.encodedPath) ?: Answer.data(rows.joinToString(",", "[", "]")) }
        val world = World(server)
        main.run { body(IllnessStore(IllnessRepository(world.api, world.outbox), undo)) }
    }

    @Test
    fun `the list falls into what runs and what is over`() = onStore(episode("a"), episode("b", resolvedAt = "2026-06-09T08:00:00.000Z")) { store ->
        store.load()
        assertEquals(2, store.episodes.size)
        assertEquals(listOf("a"), store.activeEpisodes.map { it.id })
        assertEquals(listOf("b"), store.resolvedEpisodes.map { it.id })
        assertTrue(store.hasActiveEpisode)
    }

    @Test
    fun `without an episode that runs there is no rest`() = onStore(episode("b", resolvedAt = "2026-06-09T08:00:00.000Z")) { store ->
        store.load()
        assertFalse(store.hasActiveEpisode)
    }

    @Test
    fun `a deleted episode goes at once, with the way back`() =
        onStore(episode("a"), other = { method, _ -> if (method == "DELETE") Answer.data("""{"deleted":true}""") else null }) { store ->
            store.load()
            store.deleteEpisode(store.episodes.single(), undoMessage = "removed")
            assertTrue(store.episodes.isEmpty())
            assertEquals("removed", undo.current?.message)
        }

    @Test
    fun `a deletion that is refused puts the row back`() = onStore(episode("a"), other = { method, _ -> if (method == "DELETE") Answer(422, """{"data":null,"error":"boom"}""") else null }) { store ->
        store.load()
        store.deleteEpisode(store.episodes.single(), undoMessage = "removed")
        assertEquals(listOf("a"), store.episodes.map { it.id })
        assertNotNull(store.lastError)
    }

    @Test
    fun `an opened episode brings all its days`() = onStore(
        episode("a"),
        other = { _, path ->
            when {
                path.endsWith("/day-logs") -> dayLogs(dayLog("d2", "2026-06-03", 1), dayLog("d1", "2026-06-02", 2))
                path.endsWith("/correlation") -> Answer(404, """{"data":null,"error":"Not found"}""")
                else -> null
            }
        },
    ) { store ->
        store.load()
        store.select(store.episodes.single())
        assertEquals(2, store.dayLogsByDate.size)
        assertEquals(2, store.dayLogsByDate["2026-06-02"]?.functionalImpact)
        assertEquals("d2", store.dayLogsByDate["2026-06-03"]?.id)
    }

    @Test
    fun `days that could not be read are no empty timeline`() = onStore(other = { _, _ -> Answer(503, """{"data":null,"error":"temporarily unavailable"}""") }) { store ->
        store.loadDayLogs(episodeId = "a")
        assertEquals(IllnessDayLogTimelineState.Error, store.dayLogTimelineState)
        assertTrue(store.dayLogsByDate.isEmpty())
    }

    @Test
    fun `the days of one episode never stand under the next`() = onStore(
        episode("a"), episode("b"),
        other = { _, path ->
            when {
                path.endsWith("/episodes/a/day-logs") -> dayLogs(dayLog("d1", "2026-06-02", 1))
                path.endsWith("/day-logs") -> dayLogs()
                path.endsWith("/correlation") -> Answer(404, """{"data":null,"error":"x"}""")
                else -> null
            }
        },
    ) { store ->
        store.load()
        store.select(store.episodes[0])
        assertEquals(1, store.dayLogsByDate.size)
        store.select(store.episodes[1])
        assertTrue(store.dayLogsByDate.isEmpty())
    }

    @Test
    fun `undo brings a deleted episode back from the server`() = onStore(
        episode("a"),
        other = { method, path ->
            when {
                path.endsWith("/restore") -> Answer.data(episode("a"))
                method == "DELETE" -> Answer.data("""{"deleted":true}""")
                else -> null
            }
        },
    ) { store ->
        store.load()
        store.deleteEpisode(store.episodes.single(), undoMessage = "removed")
        assertTrue(store.episodes.isEmpty())
        undo.performUndo()
        assertTrue("${server.asked}", "POST /api/illness/episodes/a/restore" in server.asked)
        assertEquals(listOf("a"), store.episodes.map { it.id })
    }

    @Test
    fun `an ongoing condition that cannot end says so`() = onStore(
        episode("a", lifecycle = "CHRONIC_ONGOING"),
        other = { _, path -> if (path.endsWith("/resolve")) Answer.refusal(422, "illness.episode.chronic-no-resolve", "Ongoing condition cannot be resolved") else null },
    ) { store ->
        store.load()
        assertFalse(store.resolveEpisode(id = "a"))
        assertTrue(store.lastErrorWasChronicNoResolve)
    }

    @Test
    fun `what the server found stands under the episode`() = onStore(
        episode("a"),
        other = { _, path ->
            if (!path.endsWith("/correlation")) {
                null
            } else {
                Answer.data(
                    """{"episodeId":"a","status":"ok","value":{"episodeId":"a","preOnset":[],"nadir":[],"returns":[],"recoveryGapDays":4,"feltBetterDay":null,"redFlags":[]},"coverage":{"requiredInputs":4,"presentInputs":4,"historyDays":90,"missing":[]},"confidence":null,"provenance":{"inputs":[],"source":"server","windowDays":90,"computedAt":"2026-06-10T00:00:00.000Z"},"reason":null}""",
                )
            }
        },
    ) { store ->
        store.load()
        store.loadCorrelation(episodeId = "a")
        assertEquals(IllnessDerivedStatus.ok, store.correlation?.status)
        assertEquals(4.0, store.correlation?.value?.recoveryGapDays)
        assertFalse(store.isDisabled)
    }

    @Test
    fun `findings that are not there are no error`() =
        onStore(episode("a"), other = { _, path -> if (path.endsWith("/correlation")) Answer(404, """{"data":null,"error":"Not found"}""") else null }) { store ->
            store.load()
            store.loadCorrelation(episodeId = "a")
            assertNull(store.correlation)
            assertFalse(store.isDisabled)
            assertNull(store.lastError)
        }

    @Test
    fun `a journal that is switched off keeps nothing and is no error`() =
        onStore(other = { _, _ -> Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"illness.disabled","module":"illness"}}""") }) { store ->
            store.load()
            assertTrue(store.isDisabled)
            assertTrue(store.episodes.isEmpty())
            assertNull(store.lastError)
        }
}
