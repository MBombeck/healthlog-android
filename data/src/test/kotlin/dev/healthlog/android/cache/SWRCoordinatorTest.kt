package dev.healthlog.android.cache

import dev.healthlog.android.context
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SWRCoordinatorTest {
    private class Connection(var online: Boolean = true) : ReachabilityProviding {
        override val isOnlineStream: Flow<Boolean> = MutableStateFlow(online)
        override suspend fun isCurrentlyOnline(): Boolean = online
    }

    private val zone = ZoneId.of("Europe/Berlin")
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val connection = Connection()
    private val shelf = SWRCache.makeInMemory(context)
    private val swr = SWRCoordinator(shelf, connection)
    private val key = CacheKey.MedicationsList

    @Before
    fun holdTheMoment() = HLClock.hold(now, zone)

    @After
    fun letGo() = HLClock.release()

    private suspend fun read(value: String): List<SWRState<List<String>>> =
        swr.observe<List<String>>(key) { listOf(value) }.toList().also { swr.drainPendingWrites() }

    @Test
    fun `first what is stored, then what the server says`() = runBlocking {
        assertEquals(listOf(SWRState.Empty, SWRState.Fresh(listOf("a"))), read("a"))
        assertEquals("fresh for a minute", listOf(SWRState.Cached(listOf("a"), age = 0.0), SWRState.Fresh(listOf("a"))), read("b"))
        HLClock.hold(now.plusSeconds(61), zone)
        assertEquals(listOf(SWRState.Cached(listOf("a"), age = 61.0), SWRState.Fresh(listOf("b"))), read("b"))
    }

    @Test
    fun `without a network the stored answer is all there is`() = runBlocking {
        read("a")
        connection.online = false
        HLClock.hold(now.plusSeconds(3600), zone)
        assertEquals(listOf(SWRState.Cached(listOf("a"), age = 3600.0)), read("b"))
    }

    /** The medications: a list that is gone reads as "none" to somebody without a connection. */
    @Test
    fun `after a change the list is old but still there`() = runBlocking {
        read("a")
        swr.invalidate(listOf(key, CacheKey.HealthScore))
        assertEquals(SWRState.Fresh(listOf("b")), read("b").last())
        swr.invalidate(listOf(key))
        connection.online = false
        assertEquals(listOf(SWRState.Cached(listOf("b"), age = 61.0)), read("c"))
    }

    @Test
    fun `a failure keeps the last answer in view`() = runBlocking {
        read("a")
        HLClock.hold(now.plusSeconds(61), zone)
        val states = swr.observe<List<String>>(key) { throw HLError.Offline }.toList()
        assertEquals(listOf(SWRState.Cached(listOf("a"), age = 61.0), SWRState.Failed(HLError.Offline, lastKnown = listOf("a"))), states)
    }

    @Test
    fun `two readers at once are one request`() = runBlocking {
        val asked = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val readers = List(3) {
            async {
                swr.fetchCachingFirst<List<String>>(key) {
                    asked.incrementAndGet()
                    gate.await()
                    listOf("a")
                }
            }
        }
        while (asked.get() == 0) yield()
        gate.complete(Unit)
        assertEquals(List(3) { listOf("a") }, readers.awaitAll())
        assertEquals(1, asked.get())
    }

    /** `SWRFresherRowTests`: the second one looked before the first one asked, and asks after it was answered. */
    @Test
    fun `a row someone else fetched meanwhile answers, unless the caller insists`() = runBlocking {
        val asked = AtomicInteger()
        val fetch: suspend () -> List<String> = { listOf("${asked.incrementAndGet()}") }
        var other: (suspend () -> Unit)? = null
        // The network is asked for between the look and the question.
        val slow = object : ReachabilityProviding {
            override val isOnlineStream: Flow<Boolean> = MutableStateFlow(true)
            override suspend fun isCurrentlyOnline(): Boolean {
                val between = other
                other = null
                between?.invoke()
                return true
            }
        }
        val swr = SWRCoordinator(shelf, slow)
        assertEquals(listOf("1"), swr.fetchCachingFirst<List<String>>(key, fetch = fetch))
        swr.drainPendingWrites()

        HLClock.hold(now.plusSeconds(61), zone)
        other = { swr.fetchCachingFirst<List<String>>(key, forceRevalidate = true, fetch = fetch) }
        assertEquals("served by the other one", listOf("2"), swr.fetchCachingFirst<List<String>>(key, fetch = fetch))
        swr.drainPendingWrites()

        HLClock.hold(now.plusSeconds(200), zone)
        other = { swr.fetchCachingFirst<List<String>>(key, forceRevalidate = true, fetch = fetch) }
        assertEquals("insists", listOf("4"), swr.fetchCachingFirst<List<String>>(key, forceRevalidate = true, fetch = fetch))
    }

    @Test
    fun `what was asked for one account is not stored for the next`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val late = async {
            try {
                swr.fetchCachingFirst<List<String>>(key) {
                    asked.complete(Unit)
                    gate.await()
                    listOf("of the old account")
                }
            } catch (error: HLError) {
                error
            }
        }
        asked.await()
        swr.invalidateAll()
        gate.complete(Unit)
        late.await()
        swr.drainPendingWrites()
        assertNull(swr.peek<List<String>>(key))
        assertEquals(0, shelf.rowCount())
    }

    @Test
    fun `an own change is not overwritten by an older answer`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = async {
            swr.fetchCachingFirst<List<String>>(key) {
                asked.complete(Unit)
                gate.await()
                listOf("before the change")
            }
        }
        asked.await()
        swr.writeThrough(key, listOf("after the change"))
        gate.complete(Unit)
        slow.await()
        swr.drainPendingWrites()
        assertEquals(listOf("after the change"), swr.peek<List<String>>(key)?.value)
    }

    @Test
    fun `who reads after a change does not wait for a request from before it`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = async {
            swr.fetchCachingFirst<List<String>>(key) {
                asked.complete(Unit)
                gate.await()
                listOf("before the change")
            }
        }
        asked.await()
        swr.invalidate(listOf(key))
        assertEquals(0, swr.inflightCounts.value)
        assertEquals(listOf("after the change"), swr.fetchCachingFirst<List<String>>(key) { listOf("after the change") })
        gate.complete(Unit)
        assertEquals("the first reader still gets its answer", listOf("before the change"), slow.await())
        swr.drainPendingWrites()
        assertEquals(listOf("after the change"), swr.peek<List<String>>(key)?.value)
    }

    @Test
    fun `the oldest rows go first`() = runBlocking {
        for (days in 1..5) {
            HLClock.hold(now.plusSeconds(days.toLong()), zone)
            swr.writeThrough(CacheKey.MoodEntries(days), listOf("$days"))
        }
        assertEquals(2, swr.sweepKeepingNewest(maxRows = 3))
        assertNull(swr.peek<List<String>>(CacheKey.MoodEntries(2)))
        assertEquals(listOf("3"), swr.peek<List<String>>(CacheKey.MoodEntries(3))?.value)
    }
}
