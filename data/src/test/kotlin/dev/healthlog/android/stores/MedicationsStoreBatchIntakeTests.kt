package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Take all due doses": each goes its own way, and one undo takes them all back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationsStoreBatchIntakeTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private val scheduled: Instant = Instant.parse("2026-12-23T07:00:00Z")
    private val now: Instant = scheduled.plusSeconds(3600)
    private val undo = UndoCoordinator()
    private val taken = mutableSetOf<String>()
    private var post: (String) -> Answer = { id -> Answer.data("""{"entries":[{"index":0,"status":"updated","id":"$id","syncVersion":2}]}""").also { taken += id } }

    @Before
    fun answer() {
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
        server.answer = { request ->
            val path = request.url.encodedPath
            when {
                request.method == "GET" && path == "/api/medications" -> Answer.data(
                    "[" + listOf("1", "2").joinToString(",") { """{"id":"med-$it","name":"M$it","dose":"10 mg","active":true,"schedules":[]}""" } + "]",
                )
                request.method == "GET" && request.url.queryParameter("scope") == "today" -> Answer.data(
                    "[" + listOf("1", "2").joinToString(",") {
                        """{"id":"intake-$it","medicationId":"med-$it","scheduledAt":"2026-12-23T07:00:00.000Z","status":"pending"}"""
                    } + "]",
                )
                request.method == "GET" && path.endsWith("/intake") -> Answer.data(
                    """{"events":[${listOf("1", "2").filter { "med-$it" in path && "intake-$it" in taken }.joinToString(",") { TAKEN.replace("#", it) }}],"meta":{}}""",
                )
                request.method == "GET" -> Answer.data("[]")
                request.method == "DELETE" -> Answer.data("null").also { taken -= path.substringAfterLast('/') }
                else -> post(if (Regex("(med|intake)-1").containsMatchIn(path + request.body?.utf8().orEmpty())) "intake-1" else "intake-2")
            }
        }
    }

    @After
    fun release() = HLClock.release()

    private suspend fun store() = InMemoryUserDefaults().let { defaults ->
        MedicationCapabilities.record(setOf(MedicationCapability.undoPrecondition), defaults)
        val world = World(server)
        MedicationsStore(MedicationsRepository(world.api, world.outbox, capabilityDefaults = defaults), undoCoordinator = undo, capabilityDefaults = defaults).apply { load() }
    }

    private val both = listOf("intake-1", "intake-2")

    @Test
    fun `all due doses are taken, with one undo for all of them`() = main.run {
        val store = store()
        val outcome = store.markAllDueQuick(both, now = now)
        assertEquals(BatchIntakeOutcome(confirmed = 2, failed = 0), outcome)
        assertTrue(outcome.allConfirmed)
        assertEquals(listOf(IntakeStatus.taken, IntakeStatus.taken), store.todayIntakes.map { it.status })
        assertEquals(localized("med.take_all.recorded", 2), undo.current?.message)
        undo.performUndo()
        assertEquals(listOf(IntakeStatus.pending, IntakeStatus.pending), store.todayIntakes.map { it.status })
    }

    @Test
    fun `what waits for the network counts as noted`() = main.run {
        val store = store()
        post = { Answer(503) }
        assertEquals(BatchIntakeOutcome(confirmed = 2, failed = 0), store.markAllDueQuick(both, now = now))
        assertEquals(listOf(IntakeStatus.taken, IntakeStatus.taken), store.todayIntakes.map { it.status })
    }

    @Test
    fun `a refused dose is counted, never kept quiet`() = main.run {
        val store = store()
        post = { if (it == "intake-1") Answer(422, """{"data":null,"error":"validation"}""") else Answer.data("""{"entries":[{"index":0,"status":"updated","id":"$it"}]}""") }
        val outcome = store.markAllDueQuick(both, now = now)
        assertEquals(BatchIntakeOutcome(confirmed = 1, failed = 1), outcome)
        assertFalse(outcome.allConfirmed)
    }

    private companion object {
        const val TAKEN =
            """{"id":"intake-#","medicationId":"med-#","scheduledFor":"2026-12-23T07:00:00.000Z","takenAt":"2026-12-23T08:00:00.000Z","skipped":false,"syncVersion":2}"""
    }
}
