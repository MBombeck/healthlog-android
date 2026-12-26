package dev.healthlog.android.stores

import dev.healthlog.android.repositories.OwnDoseWrite
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.Task
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.rules.ExternalResource

/** What still runs belongs to the test that ends. It would meet the change of the main thread, or the next test. */
@OptIn(ExperimentalCoroutinesApi::class)
fun letGoOfMain() {
    // One that has ended no longer names its parent.
    val running = checkNotNull(Task { awaitCancellation() }.parent).children.toList() - lost
    running.forEach { it.cancel() }
    runBlocking { withTimeoutOrNull(1.seconds) { running.joinAll() } }
    lost += running.filterNot { it.isCompleted }
    Dispatchers.resetMain()
    // They lead to the container of this test, and the next one would wait there for a main thread it holds itself.
    OwnDoseWrite.onRecorded = null
    OwnDoseWrite.onGivenUp = null
    OwnDoseWrite.onEdited = null
    // Every page asks the clock for this zone.
    ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
}

/** Jobs whose thread is gone. They never end, and no later test waits for them again. */
private val lost: MutableSet<Job> = Collections.synchronizedSet(mutableSetOf())

/** A main thread for the stores of one test. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainThread : ExternalResource() {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    override fun before() = Dispatchers.setMain(thread)

    override fun after() {
        letGoOfMain()
        thread.close()
    }

    fun run(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }
}
