package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a flow, one step after the other, cannot show: two things on their way at once. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewRacesTest {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** Holds the first answer until the test lets it go. */
    private val held = CountDownLatch(1)

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        held.countDown()
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun waitForRequests(count: Int) {
        repeat(500) {
            if (server.requests.size >= count) return
            delay(10)
        }
        throw AssertionError("Waited in vain for request $count, there were ${server.asked}")
    }

    private fun hold(answer: Answer): Answer {
        check(held.await(30, TimeUnit.SECONDS)) { "The test never let the answer go" }
        return answer
    }

    private fun layoutStore() =
        DashboardLayoutStore(DashboardRepository(World(server).api), defaults = InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true)))

    @Test
    fun `an earlier save that fails does not take the later change back`() = onMain {
        server.answer = { request ->
            val sent = request.body?.utf8().orEmpty()
            if (server.requests.indexOf(request) == 0) hold(Answer.refusal(422, "dashboard.invalid")) else Answer.data(sent)
        }
        val store = layoutStore()
        val first = async { store.setPinned(forId = "weight", pinned = false) }
        waitForRequests(1)
        store.setPinned(forId = "pulse", pinned = false)
        assertEquals(false to false, store.isPinned("weight") to store.isPinned("pulse"))
        held.countDown()
        first.await()
        assertEquals(false to false, store.isPinned("weight") to store.isPinned("pulse"))
        assertNull("the later one went through", store.error)
    }

    @Test
    fun `a save that answers after the sign-out lands nowhere`() = onMain {
        server.answer = { request -> hold(Answer.data(request.body?.utf8().orEmpty())) }
        val store = layoutStore()
        val saving = async { store.setPinned(forId = "weight", pinned = false) }
        waitForRequests(1)
        store.clearOnLogout()
        held.countDown()
        saving.await()
        assertTrue(store.isPinned("weight"))
        assertNull(store.lastUpdatedAt)
    }

    @Test
    fun `a question answered while the page is read stays away and the page is read again`() = onMain {
        val asks = """{"worthALook":[],"asks":[{"itemKey":"ask-1","kind":"sleep_rating","title":"How was the night?"}]}"""
        server.answer = { request -> if (server.requests.indexOf(request) == 0) hold(Answer.data(asks)) else Answer.data(asks) }
        val store = DailyDigestStore(DailyDigestRepository(World(server).api, featureKeys = { null }), defaults = InMemoryUserDefaults())
        store.morningOffered = { false }
        val reading = async { store.load() }
        waitForRequests(1)
        assertTrue(store.settleAsk(itemKey = "ask-1") { true })
        assertEquals(setOf("ask-1"), store.heldAskKeys)
        held.countDown()
        reading.await()
        assertEquals("the read that began before the answer is followed by one more", 2, server.requests.size)
        // The second read began after the answer: what it says is true, also when the question is still there.
        assertEquals(1, store.shownAsks.size)
        assertEquals(emptySet<String>(), store.heldAskKeys)
    }
}
