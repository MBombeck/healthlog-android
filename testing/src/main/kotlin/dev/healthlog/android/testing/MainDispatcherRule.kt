package dev.healthlog.android.testing

import dev.healthlog.android.util.Task
import java.util.Collections
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.rules.ExternalResource

/**
 * The main actor for tests of stores: `runTest(main.dispatcher) { … }`. Work is
 * queued and runs in order, as it does on the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : ExternalResource() {
    override fun before() = Dispatchers.setMain(dispatcher)
    override fun after() = Dispatchers.resetMain()
}

/**
 * Ends the test on a main thread of its own. What still runs belongs to it: an answer that comes back just then would
 * meet the change of the main thread, and the library fails the test for that.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun letGoOfMainThread() {
    // One that has ended no longer names its parent.
    val running = checkNotNull(Task { awaitCancellation() }.parent).children.toList() - lost
    running.forEach { it.cancel() }
    runBlocking { withTimeoutOrNull(1.seconds) { running.joinAll() } }
    lost += running.filterNot { it.isCompleted }
    Dispatchers.resetMain()
}

/** Jobs whose thread is gone. They never end, and no later test waits for them again. */
private val lost: MutableSet<Job> = Collections.synchronizedSet(mutableSetOf())
