package dev.healthlog.sync

import android.content.Intent
import android.os.Build
import android.os.Looper
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import dev.healthlog.sync.health.DataGroup
import dev.healthlog.sync.sync.Notifier
import dev.healthlog.sync.sync.SyncReceiver
import dev.healthlog.sync.sync.SyncWorker
import java.security.Security
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** A first import against a Health Connect that always has more to read, and what the person and Android do to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ImportPauseTest {
    private val context = RuntimeEnvironment.getApplication()
    private val host = SyncHost(context, World)
    private val state get() = host.appState
    private val server = MockWebServer()
    private val runBudget = SyncWorker.runBudget
    private val foregroundRound = SyncWorker.foregroundRound

    @Before
    fun pairedWithMoreToImportThanOneRunManages() {
        Security.addProvider(FakeKeystore)
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        installHealthConnect(context)
        host.healthConnect = { healthConnect(emptyList(), next = "token", hasMore = true) }
        server.start()
        SyncHost.install(host)
        // Every run is out of time at once.
        SyncWorker.runBudget = Duration.ZERO
        SyncWorker.foregroundRound = Duration.ZERO
        runBlocking {
            host.disconnect()
            state.savePairing(server.url("/").toString(), FakeKeystore.seal("token"))
            state.agree(DataGroup.entries.toSet(), setOf(DataGroup.BODY))
        }
    }

    @After
    fun leaveNothingBehind() {
        SyncWorker.runBudget = runBudget
        SyncWorker.foregroundRound = foregroundRound
        runBlocking { host.disconnect() }
        SyncHost.install(null)
        server.close()
        Security.removeProvider(FakeKeystore.name)
    }

    private fun worker(trigger: String, attempt: Int = 0) =
        TestListenableWorkerBuilder<SyncWorker>(context, workDataOf(SyncWorker.KEY_TRIGGER to trigger)).setRunAttemptCount(attempt).build()

    private fun serverAnswers() = server.enqueue(MockResponse.Builder().body("""{"data":{"wantedTypes":["WeightRecord"]},"error":null}""").build())

    /** What WorkManager still holds, by when it starts. */
    private fun delays(): List<Long> = runBlocking {
        WorkManager.getInstance(context).getWorkInfosByTagFlow(SyncWorker::class.java.name).first()
            .filter { !it.state.isFinished && it.periodicityInfo == null }.map { it.initialDelayMillis }
    }

    private fun tapPause() {
        SyncReceiver().onReceive(context, shadowOf(Notifier.pause(context)).savedIntent)
        val end = System.nanoTime() + 10_000_000_000
        while (runBlocking { !state.importHeld() } || host.scope.coroutineContext[Job]!!.children.any()) {
            assertTrue("The receiver did not finish.", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** A first import in its foreground service, waiting for a server that does not answer its second round. */
    private fun CoroutineScope.importAtWork() = async(Dispatchers.Default) { worker(SyncWorker.TRIGGER_MANUAL).doWork() }.also {
        secondRoundHangs()
    }

    private fun secondRoundHangs() {
        serverAnswers()
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
        // The second question to the server is the same run going on.
        repeat(2) { assertNotNull(server.takeRequest(10, TimeUnit.SECONDS)) }
    }

    @Test
    fun `the button ends the import at work, in the middle of a request`() = runBlocking {
        val import = importAtWork()
        // The user had opened the context and changed something while it ran.
        assertEquals(Result.success(), worker(SyncWorker.TRIGGER_MANUAL).doWork())
        SyncWorker.syncAfterChange(context)
        assertEquals(listOf(0L), delays())

        tapPause()
        assertEquals(Result.success(), withTimeout(10_000) { import.await() })
        assertEquals("nothing starts again by itself", emptyList<Long>(), delays())
        assertTrue(state.status.first().importPaused)
        SyncWorker.syncNow(context)
        assertFalse("a tap goes on with it", state.status.first().importPaused)
    }

    @Test
    fun `after a pause the import takes one short step an hour`() = runBlocking {
        SyncWorker.schedulePeriodic(context)
        state.holdImport()
        for (trigger in listOf(SyncWorker.TRIGGER_PERIODIC, SyncWorker.TRIGGER_MANUAL)) {
            serverAnswers()
            assertEquals(Result.success(), worker(trigger).doWork())
            assertTrue(state.status.first().backfillPending)
            assertEquals(trigger, emptyList<Long>(), delays())
            // Nor when the server asks to come back later.
            server.enqueue(MockResponse.Builder().code(429).setHeader("Retry-After", "5").build())
            assertEquals(Result.success(), worker(trigger).doWork())
            assertEquals(trigger, emptyList<Long>(), delays())
        }
        val hourly = WorkManager.getInstance(context).getWorkInfosByTagFlow(SyncWorker::class.java.name).first().single { it.periodicityInfo != null }
        assertEquals(WorkInfo.State.ENQUEUED, hourly.state)
    }

    @Test
    fun `after Android's six hours the short steps follow each other`() = runBlocking {
        state.holdImport(until = System.currentTimeMillis() + 3_600_000)
        serverAnswers()
        assertEquals(Result.success(), worker(SyncWorker.TRIGGER_CONTINUE).doWork())
        assertEquals(listOf(60_000L), delays())
    }

    @Test
    fun `a run stopped by Android is not done, and after six hours the import stays out of the foreground for a day`() = runBlocking {
        var ended: Result? = null
        val worker = worker(SyncWorker.TRIGGER_MANUAL)
        val import = launch(Dispatchers.Default) { ended = worker.doWork() }
        secondRoundHangs()

        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.VANILLA_ICE_CREAM)
        try {
            worker.stop(WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT)
            import.cancelAndJoin()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 33)
        }
        assertEquals(null, ended)
        assertTrue(state.importHeld())
        assertFalse(state.importHeld(now = System.currentTimeMillis() + Duration.ofHours(25).toMillis()))
    }

    @Test
    fun `a paused import stays out of the foreground until the user opens the context or syncs`() = runBlocking {
        for (start in listOf<suspend () -> Unit>({ SyncWorker.syncOnOpen(context) }, { SyncWorker.syncNow(context) })) {
            state.holdImport()
            // A change alone is no wish to go on with it, nor is the hourly run.
            SyncWorker.syncAfterChange(context)
            SyncWorker.schedulePeriodic(context)
            assertTrue(state.importHeld(now = Long.MAX_VALUE - 1))
            start()
            assertFalse(state.importHeld())
        }
        // After Android's six hours only for a while.
        state.holdImport(until = 1_000)
        assertTrue(state.importHeld(now = 999))
        assertFalse(state.importHeld(now = 1_000))
    }

    @Test
    fun `an update of the app plans the hourly run anew without anyone opening it`() {
        runBlocking {
            SyncWorker.schedulePeriodic(context)
            state.setWifiOnly(true)
        }
        val update = Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(context.packageName)
        assertTrue(context.packageManager.queryBroadcastReceivers(update, 0).any { it.activityInfo.name == SyncReceiver::class.java.name })
        SyncReceiver().onReceive(context, update)
        runBlocking { withTimeout(10_000) { host.scope.coroutineContext[Job]!!.children.forEach { it.join() } } }
        val hourly = runBlocking { WorkManager.getInstance(context).getWorkInfosByTagFlow(SyncWorker::class.java.name).first() }.single { it.periodicityInfo != null }
        assertEquals(NetworkType.UNMETERED, hourly.constraints.requiredNetworkType)
    }
}
