package dev.healthlog.android.util

import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Loads that go on although their page went away, and end with the account. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutlivingLoadsTests {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** Where a load stands until the test lets it on. */
    private class Gate {
        val entered = CompletableDeferred<Unit>()
        private val opened = CompletableDeferred<Unit>()
        fun open() = opened.complete(Unit)
        suspend fun pass(honoursCancellation: Boolean = true) {
            entered.complete(Unit)
            if (honoursCancellation) opened.await() else withContext(NonCancellable) { opened.await() }
        }
    }

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    @Test
    fun `the page goes away in the middle, the load arrives, and the way back asks for nothing`() = onMain {
        val freshness = LoadFreshness(network = NetworkReturn())
        val gate = Gate()
        var loads = 0
        val load: suspend () -> Boolean = {
            loads += 1
            gate.pass()
            currentCoroutineContext().isActive
        }
        val page = launch { freshness.runOutlivingView("k", load = load) }
        gate.entered.await()
        page.cancel()
        gate.open()
        page.join()
        assertTrue("it ran to its end and is stamped", freshness.isFresh("k"))
        freshness.runOutlivingView("k", load = load)
        assertEquals(1, loads)
    }

    @Test
    fun `coming back while it still runs waits for it`() = onMain {
        val freshness = LoadFreshness(network = NetworkReturn())
        val gate = Gate()
        var loads = 0
        val load: suspend () -> Boolean = {
            loads += 1
            gate.pass()
            true
        }
        val first = launch { freshness.runOutlivingView("k", load = load) }
        gate.entered.await()
        first.cancel()
        val second = launch { freshness.runOutlivingView("k", load = load) }
        repeat(50) { yield() }
        assertTrue("it did not wait", second.isActive)
        gate.open()
        joinAll(first, second)
        assertEquals(1, loads)
    }

    @Test
    fun `another key ends the load that ran`() = onMain {
        val freshness = LoadFreshness(network = NetworkReturn())
        val gate = Gate()
        val month = launch {
            freshness.runOutlivingView("month") {
                gate.pass()
                true
            }
        }
        gate.entered.await()
        freshness.runOutlivingView("year") { true }
        month.join()
        assertFalse("an ended load is never stamped", freshness.isFresh("month"))
        assertTrue(freshness.isFresh("year"))
    }

    @Test
    fun `a sign-out ends the load before the stores are cleared, and it leaves no stamp`() = onMain {
        val loads = OutlivingLoads.shared
        val freshness = LoadFreshness(network = NetworkReturn())
        val gate = Gate()
        var store = "old account"
        val page = launch {
            freshness.runOutlivingView("k") {
                gate.pass()
                store = "old account, late"
                true
            }
        }
        gate.entered.await()
        page.cancel()
        loads.cancelAll()
        loads.settle()
        assertTrue("nothing of the old account is left running", loads.isIdle)
        store = ""
        gate.open()
        page.join()
        assertEquals("", store)
        assertFalse(freshness.isFresh("k"))
    }

    @Test
    fun `one that ignores its end cannot hang the sign-out`() = onMain {
        val loads = OutlivingLoads()
        val gate = Gate()
        val task = loads.start { gate.pass(honoursCancellation = false) }
        gate.entered.await()
        loads.cancelAll()
        loads.settle(within = 50)
        assertFalse(loads.isIdle)
        gate.open()
        task.join()
        assertTrue(loads.isIdle)
    }

    @Test
    fun `one cancelled before its first step is not waited for`() = onMain {
        val loads = OutlivingLoads()
        val task = loads.start { awaitCancellation() }
        loads.cancelAll()
        task.join()
        assertTrue(loads.isIdle)
    }

    @Test
    fun `a sign-out from within a load does not wait for itself, only for the others`() = onMain {
        val loads = OutlivingLoads()
        val gate = Gate()
        var otherEnded = false
        val other = loads.start {
            try {
                gate.pass(honoursCancellation = false)
            } finally {
                otherEnded = true
            }
        }
        gate.entered.await()
        var endedBeforeTheClear = false
        var waited = 0L
        val task = loads.start {
            val start = System.nanoTime()
            loads.cancelAll()
            gate.open()
            loads.settle(within = 20_000)
            waited = (System.nanoTime() - start) / 1_000_000
            endedBeforeTheClear = otherEnded
        }
        joinAll(task, other)
        assertTrue("the stores were cleared with another load still running", endedBeforeTheClear)
        assertTrue("it waited for its own end: $waited ms", waited < 10_000)
    }
}
