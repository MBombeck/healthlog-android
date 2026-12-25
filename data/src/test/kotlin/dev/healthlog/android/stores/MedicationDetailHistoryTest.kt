package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opening the page of a medication reads what the page shows. With the ledger of the server one page of intakes is enough. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationDetailHistoryTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private var total = 1121
    private var hasLedger = true
    private var name = "Lisinopril"

    /** One dose a day, the newest first. */
    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
        server.answer = { request ->
            val url = request.url
            when {
                url.encodedPath == "/api/medications" ->
                    Answer.data("""[{"id":"med-1","name":"$name","dose":"10 mg","active":true,"schedules":[],"deliveryForm":"${if (name == "Mounjaro") "INJECTION" else "ORAL"}"}]""")
                url.encodedPath == "/api/medications/med-1/intake" -> {
                    val offset = url.queryParameter("offset")?.toInt() ?: 0
                    val limit = checkNotNull(url.queryParameter("limit")).toInt()
                    val events = (offset until minOf(total, offset + limit)).joinToString(",") { day ->
                        val at = now.minus(day.toLong(), ChronoUnit.DAYS)
                        """{"id":"i$day","scheduledFor":"$at","takenAt":"$at","skipped":false}"""
                    }
                    Answer.data("""{"events":[$events],"meta":{"total":$total,"limit":$limit,"offset":$offset}}""")
                }
                url.encodedPath == "/api/medications/med-1/dose-history" && hasLedger ->
                    Answer.data("""{"from":"2026-11-23T00:00:00.000Z","to":"2026-12-23T00:00:00.000Z","rows":[]}""")
                else -> Answer(404)
            }
        }
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun loaded(): MedicationDetailStore {
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        return MedicationDetailStore(medication = repo.list().single(), repo = repo).apply { load() }
    }

    private fun pages() = server.requests.count { it.url.encodedPath == "/api/medications/med-1/intake" }

    @Test
    fun `a tablet with the ledger of the server reads one page, and the next one on demand`() = onMain {
        val store = loaded()
        assertNotNull(store.doseHistory)
        assertEquals(1, pages())
        assertTrue(store.hasMoreIntakes)
        store.loadMoreIntakes()
        assertEquals(2, pages())
        assertEquals(60, store.intakes.size)
        assertEquals(1121, store.intakesMeta?.total)
    }

    @Test
    fun `an injection and an older server still read all of it`() = onMain {
        name = "Mounjaro"
        assertEquals(1121, loaded().intakes.size)
        assertTrue("${pages()} requests", pages() <= 8)
        name = "Lisinopril"
        hasLedger = false
        val store = loaded()
        assertEquals(1121, store.intakes.map { it.id }.toSet().size)
        assertEquals(false, store.hasMoreIntakes)
    }
}
