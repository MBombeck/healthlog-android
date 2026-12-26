package dev.healthlog.android.cache

import dev.healthlog.android.context
import dev.healthlog.android.models.MetricKind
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
import org.junit.Assert.assertTrue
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

    private fun restarted() = SWRCoordinator(shelf, connection)

    private suspend fun SWRCoordinator.sees(key: CacheKey) = observe<List<String>>(key) { throw HLError.Offline }.toList()

    /** Gone, a list reads as "none" to somebody who starts the app without a connection. In no area does a change delete it. */
    @Test
    fun `after a change every list is old, and still there after a restart without a connection`() = runBlocking {
        val changes = MetricKind.entries.map { MutationKind.MeasurementChange(it) } + listOf(
            MutationKind.MoodEntryChange, MutationKind.MedicationChange, MutationKind.MedicationIntakeChange, MutationKind.SettingsChange,
        )
        val records = listOf(CacheKey.MedicationsList, CacheKey.Allergies, CacheKey.LabsResults, CacheKey.Biomarkers, CacheKey.FamilyHistory, CacheKey.CycleProfile)
        val keys = (changes.flatMap { it.affectedKeys } + records).distinct()
        for (key in keys) swr.writeThrough(key, listOf(key.canonicalString))
        swr.invalidate(keys)
        connection.online = false
        val next = restarted()
        for (key in keys) {
            assertEquals(listOf(SWRState.Cached(listOf(key.canonicalString), age = maxOf(key.staleAfter, key.staleAfterWhenEmpty) + 1)), next.sees(key))
        }
        connection.online = true
        assertEquals("the server is asked", SWRState.Fresh(listOf("new")), restarted().observe<List<String>>(key) { listOf("new") }.toList().last())
    }

    /** The page took the entry away. The row still has it, and must not bring it back while the page is there. */
    @Test
    fun `whoever has the value does not get the old row back`() = runBlocking {
        read("a")
        swr.invalidate(listOf(key))
        connection.online = false
        assertEquals(listOf(SWRState.Empty, SWRState.Failed(HLError.Offline, lastKnown = null)), swr.sees(key))
        connection.online = true
        read("b")
        connection.online = false
        assertEquals(listOf(SWRState.Cached(listOf("b"), age = 0.0)), swr.sees(key))
    }

    @Test
    fun `a page that was not open yet falls back on the old row`() = runBlocking {
        read("a")
        val next = restarted()
        next.invalidate(listOf(key))
        connection.online = false
        assertEquals(listOf(SWRState.Cached(listOf("a"), age = 61.0)), next.sees(key))
    }

    /** An empty answer counts as new for longer. The first reading ends that too. */
    @Test
    fun `an empty list is old after a change as well`() = runBlocking {
        val series = CacheKey.MeasurementSeries(MetricKind.weight, 30)
        shelf.write(series, "[]".encodeToByteArray())
        restarted().invalidate(listOf(series))
        val age = HLClock.now().epochSecond - checkNotNull(shelf.readPayload(series)).updatedAt.epochSecond
        assertTrue("$age", age > series.staleAfterWhenEmpty)
    }

    @Test
    fun `what was deleted for good leaves nothing behind`() = runBlocking {
        read("a")
        swr.remove(listOf(key))
        assertEquals(0, shelf.rowCount())
        read("b")
        swr.invalidateAll()
        assertEquals("nor does the end of the account", 0, shelf.rowCount())
    }

    @Test
    fun `a failure keeps the last answer in view`() = runBlocking {
        read("a")
        HLClock.hold(now.plusSeconds(61), zone)
        val states = swr.observe<List<String>>(key) { throw HLError.Offline }.toList()
        assertEquals(listOf(SWRState.Cached(listOf("a"), age = 61.0), SWRState.Failed(HLError.Offline, lastKnown = listOf("a"))), states)
    }

    @Test
    fun `only where nobody answered the last answer still stands`() = runBlocking {
        for (error in listOf(HLError.Offline, HLError.Network(HLError.Underlying.Timeout), HLError.Network(HLError.Underlying.ConnectionLost))) {
            read("a")
            assertEquals(SWRState.Failed(error, lastKnown = listOf("a")), swr.observe<List<String>>(key, forceRevalidate = true) { throw error }.toList().last())
        }
        val broken = HLError.Server(500, null, "boom")
        assertEquals("nobody would know how old it is", SWRState.Failed(broken, lastKnown = null), swr.observe<List<String>>(key, forceRevalidate = true) { throw broken }.toList().last())
        connection.online = false
        assertEquals("a server that is broken today says nothing about the row", SWRState.Cached(listOf("a"), age = 0.0), restarted().sees(key).first())
    }

    /** Not this account's any more, or gone: a start without a connection must not show it either. */
    @Test
    fun `what the server denies leaves the phone`() = runBlocking {
        val denials = listOf(
            HLError.Server(403, "auth.forbidden", "no"), HLError.Server(404, "http.not_found", "gone"), HLError.Server(410, "http.gone", "gone"), HLError.ModuleDisabled("medications"),
        )
        val ways: List<suspend (HLError) -> Any?> = listOf(
            { error -> swr.observe<List<String>>(key, forceRevalidate = true) { throw error }.toList().last().also { assertEquals(SWRState.Failed(error, lastKnown = null), it) } },
            { error -> runCatching { swr.fetchCachingFirst<List<String>>(key, forceRevalidate = true) { throw error } }.exceptionOrNull().also { assertEquals(error, it) } },
        )
        for (error in denials) for (way in ways) {
            read("a")
            way(error)
            assertNull("$error", shelf.readPayload(key))
        }
    }

    @Test
    fun `a refusal from elsewhere leaves the row`() = runBlocking {
        for (status in listOf(403, 404, 410, 502)) {
            read("a")
            swr.observe<List<String>>(key, forceRevalidate = true) { throw HLError.Server(status, null, "HTTP $status", fromElsewhere = status != 502) }.toList()
            runCatching { swr.fetchCachingFirst<List<String>>(key, forceRevalidate = true) { throw HLError.Server(status, null, "HTTP $status", fromElsewhere = status != 502) } }
            assertEquals("$status", listOf("a"), swr.peek<List<String>>(key)?.value)
        }
    }

    /** The page wrote what it knows better while the question was on its way. */
    @Test
    fun `a denial from before a change takes nothing`() = runBlocking {
        read("a")
        swr.observe<List<String>>(key, forceRevalidate = true) {
            swr.writeThrough(key, listOf("b"))
            throw HLError.Server(404, "http.not_found", "gone")
        }.toList()
        assertEquals(listOf("b"), swr.peek<List<String>>(key)?.value)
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
