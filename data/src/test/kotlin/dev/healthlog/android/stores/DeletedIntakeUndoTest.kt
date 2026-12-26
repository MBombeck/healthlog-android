package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A deleted entry comes back whole. The dose history does not name the injection site, so it is read before the entry is gone. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeletedIntakeUndoTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val slot: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val entry = PaginatedIntakeEvent(id = "row-1", takenAt = slot, skipped = false, scheduledFor = slot, injectionSite = null)

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        letGoOfMain()
        main.close()
    }

    private fun answers(tracksSites: Boolean) {
        server.answer = {
            when (it.url.encodedPath) {
                "/api/medications" -> Answer.data("""[{"id":"med-1","name":"Semaglutide","dose":"1 mg","active":true,"trackInjectionSites":$tracksSites,"schedules":[]}]""")
                "/api/medications/med-1/intake" -> Answer.data(
                    """{"events":[{"id":"row-1","takenAt":"$slot","skipped":false,"scheduledFor":"$slot","injectionSite":"ABDOMEN_LEFT"}],"meta":{"total":1,"limit":200,"offset":0}}""",
                )
                else -> Answer.data("[]")
            }
        }
    }

    private fun store() = World(server).let { world ->
        MedicationsStore(
            MedicationsRepository(world.api, world.outbox), null, UndoCoordinator(), ResolvedDoseLedger(folder.root.resolve("doses.json")),
            InMemoryUserDefaults(), ExternalTakeLog(folder.root.resolve("takes.json")),
        )
    }

    @Test
    fun `asked for only where sites are recorded and nobody knows this one`() = runBlocking {
        withContext(Dispatchers.Main) {
            answers(tracksSites = true)
            val store = store().also { it.load(force = true) }
            assertEquals("ABDOMEN_LEFT", store.completedForUndo(entry, known = null, medicationId = "med-1").injectionSite)
            server.requests.clear()
            val known = entry.copy(injectionSite = "THIGH_LEFT")
            assertEquals(known, store.completedForUndo(entry, known = known, medicationId = "med-1"))
            assertEquals("a skip has none", null, store.completedForUndo(entry.copy(takenAt = null, skipped = true), null, "med-1").injectionSite)
            assertTrue(server.requests.isEmpty())
            answers(tracksSites = false)
            store.load(force = true)
            server.requests.clear()
            assertEquals(entry, store.completedForUndo(entry, known = null, medicationId = "med-1"))
            assertTrue(server.requests.isEmpty())
            answers(tracksSites = true)
            store.load(force = true)
            server.answer = { Answer(500) }
            assertEquals("without an answer the rest still comes back", entry, store.completedForUndo(entry, known = null, medicationId = "med-1"))
        }
    }
}
