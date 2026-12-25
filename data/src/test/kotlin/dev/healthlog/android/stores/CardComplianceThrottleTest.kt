package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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

/** The rates on the cards are asked for at most every half minute, unless nobody waited for the answer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CardComplianceThrottleTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        letGoOfMain()
        main.close()
    }

    private fun store() = World(server).let { world ->
        MedicationsStore(
            MedicationsRepository(world.api, world.outbox), null, UndoCoordinator(), ResolvedDoseLedger(folder.root.resolve("doses.json")),
            InMemoryUserDefaults(), ExternalTakeLog(folder.root.resolve("takes.json")),
        )
    }

    private fun asked() = server.asked.count { "compliance" in it }

    @Test
    fun `a page left before the answer does not keep the next one waiting`() = runBlocking {
        withContext(Dispatchers.Main) {
            val held = CountDownLatch(1)
            val medications = """[{"id":"med-1","name":"Ramipril","dose":"5 mg","active":true,"schedules":[]}]"""
            server.answer = { if (it.url.encodedPath == "/api/medications") Answer.data(medications) else Answer(500) }
            val store = store().also { it.load(force = true) }
            store.lastComplianceFanoutAt = null
            store.failedComplianceFetchIDs = emptySet()
            server.requests.clear()
            server.answer = { held.await(); Answer(500) }
            val page = launch { store.refreshAllCardComplianceSnapshotsThrottled() }
            withTimeout(5_000) { while (asked() == 0) delay(10) }
            page.cancelAndJoin()
            held.countDown()
            server.answer = { Answer(500) }
            server.requests.clear()
            store.refreshAllCardComplianceSnapshotsThrottled()
            assertTrue("asked again at once", asked() > 0)
            server.requests.clear()
            store.refreshAllCardComplianceSnapshotsThrottled()
            assertEquals("answered, so half a minute holds", 0, asked())
        }
    }
}
