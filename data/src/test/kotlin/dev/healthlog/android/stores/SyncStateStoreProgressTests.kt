package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.repositories.OutboxDiscardNotice
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import java.util.concurrent.Executors
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.serializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `SyncStateStoreProgressTests.swift`, and the phases of an exchange with the server. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncStateStoreProgressTests {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun makeStore(hold: Duration = 2.5.seconds) =
        SyncStateStore(SyncStateRepository(World(server).api), drainConfirmationHold = hold, minimumSyncingHold = 40.milliseconds, doneHold = 60.milliseconds)

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(300) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what")
    }

    @Test
    fun aggregateIsPlainSum() = onMain {
        val store = makeStore()
        store.noteOutboxPending(3)
        store.noteActiveRevalidations(4)
        assertEquals(listOf(3, 4, 7), listOf(store.pendingOutboxCount, store.activeRevalidationCount, store.pendingSyncCount))
    }

    @Test
    fun drainArmsConfirmation() = onMain {
        val store = makeStore()
        store.noteOutboxPending(2)
        assertFalse(store.showsDrainConfirmation)
        store.noteOutboxPending(0)
        assertTrue(store.showsDrainConfirmation)
    }

    @Test
    fun zeroSettleStaysQuiet() = onMain {
        val store = makeStore()
        store.noteOutboxPending(0)
        assertFalse(store.showsDrainConfirmation)
    }

    @Test
    fun confirmationExpires() = onMain {
        val store = makeStore(hold = 40.milliseconds)
        store.noteOutboxPending(2)
        store.noteOutboxPending(0)
        assertTrue(store.showsDrainConfirmation)
        waitUntil("the confirmation goes") { !store.showsDrainConfirmation }
    }

    @Test
    fun newBacklogDisarms() = onMain {
        val store = makeStore()
        store.noteOutboxPending(2)
        store.noteOutboxPending(0)
        store.noteOutboxPending(1)
        assertFalse(store.showsDrainConfirmation)
        assertEquals(1, store.pendingOutboxCount)
    }

    @Test
    fun logoutDropsConfirmation() = onMain {
        val store = makeStore()
        store.noteOutboxPending(2)
        store.noteOutboxPending(0)
        store.clearOnLogout()
        assertFalse(store.showsDrainConfirmation)
    }

    @Test
    fun boundCountSinksOnDequeue() = onMain {
        val outbox = World(server).outbox
        val store = makeStore()
        store.bindOutbox(outbox)
        val rows = listOf("med-1", "med-2").map {
            OutboxQueue.Operation(kind = OutboxKind.deleteMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication(it)))
        }
        rows.forEach { outbox.enqueue(it) }
        waitUntil("two wait") { store.pendingOutboxCount == 2 }
        outbox.remove(rows[0].id)
        waitUntil("one waits") { store.pendingOutboxCount == 1 }
        outbox.remove(rows[1].id)
        waitUntil("none waits") { store.pendingOutboxCount == 0 }
        assertTrue(store.showsDrainConfirmation)
    }

    /** A write in the moment somebody begins to listen. Read first and listened to then, it was missed until the next one. */
    @Test
    fun `a write while a listener arrives is not missed`() = onMain {
        val outbox = World(server).outbox
        repeat(60) { round ->
            val heard = async(Dispatchers.Default) { outbox.changes.first { it.size == round + 1 } }
            outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication("med-$round"))))
            assertEquals("round $round", round + 1, withTimeoutOrNull(5_000) { heard.await() }?.size)
        }
    }

    @Test
    fun boundRevalidationCountFollowsFetch() = onMain {
        val coordinator = SWRCoordinator(
            SWRCache.makeInMemory(context),
            object : ReachabilityProviding {
                override val isOnlineStream = MutableStateFlow(true)
                override suspend fun isCurrentlyOnline() = true
            },
        )
        val store = makeStore()
        store.bindRevalidations(coordinator)
        val gate = CompletableDeferred<Unit>()
        val fetch = async {
            coordinator.fetchCachingFirst(CacheKey.UserProfile, String.serializer(), forceRevalidate = true) {
                gate.await()
                "fresh"
            }
        }
        waitUntil("one is on its way") { store.activeRevalidationCount == 1 }
        gate.complete(Unit)
        assertEquals("fresh", fetch.await())
        waitUntil("none is on its way") { store.activeRevalidationCount == 0 }
    }

    /** The word of the loss may come before or after the queue got empty. "Sent" never stands beside it. */
    @Test
    fun aWriteThatWasGivenUpIsNoSuccess() = onMain {
        val notice = listOf(OutboxDiscardNotice("takeMedication", OutboxDiscardNotice.Reason.serverRejected))
        val after = makeStore()
        after.noteOutboxPending(1)
        after.noteOutboxPending(0)
        after.noteDiscarded(notice)
        val before = makeStore()
        before.noteOutboxPending(1)
        before.noteDiscarded(notice)
        before.noteOutboxPending(0)
        for (store in listOf(after, before)) {
            assertFalse(store.showsDrainConfirmation)
            assertNull(store.lastOutboxDrain)
            assertEquals(SyncAttention.FailedWrites(1), store.attention(HLClock.now()))
        }
    }

    @Test
    fun anExchangeWalksThroughItsPhases() = onMain {
        server.answer = {
            Answer.data("""{"userId":"hermetic-user","timezone":"Europe/Berlin","serverNow":"2026-12-23T12:00:00.000Z","measurements":{"liveCount":3,"tombstonedCount":0}}""")
        }
        val store = makeStore()
        val exchange = async { store.handshake() }
        waitUntil("it is seen") { store.phase == SyncPhase.syncing && store.isLoading }
        exchange.await()
        assertEquals(SyncPhase.done, store.phase)
        assertEquals(3, store.state?.measurements?.liveCount)
        waitUntil("the check goes") { store.phase == SyncPhase.idle }

        server.answer = { Answer.refusal(422, "sync.state") }
        store.handshake()
        assertEquals("no check after a failure", SyncPhase.idle, store.phase)
        assertEquals(SyncAttention.Failed, store.attention(HLClock.now()))
    }
}
