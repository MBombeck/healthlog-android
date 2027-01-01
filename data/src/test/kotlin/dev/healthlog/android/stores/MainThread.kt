package dev.healthlog.android.stores

import dev.healthlog.android.repositories.OwnDoseWrite
import dev.healthlog.android.testing.letGoOfMainThread
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.rules.ExternalResource

/** What the stores of a test leave behind would meet the next one. */
fun letGoOfMain() {
    letGoOfMainThread()
    // They lead to the container of this test, and the next one would wait there for a main thread it holds itself.
    OwnDoseWrite.onRecorded = null
    OwnDoseWrite.onGivenUp = null
    OwnDoseWrite.onEdited = null
    // Every page asks the clock for this zone.
    ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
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
