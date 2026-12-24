package dev.healthlog.android.stores

import dev.healthlog.android.util.Task
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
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
    val running = checkNotNull(Task { awaitCancellation() }.parent)
    runBlocking { withTimeoutOrNull(5.seconds) { for (job in running.children.toList()) job.cancelAndJoin() } }
    Dispatchers.resetMain()
}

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
