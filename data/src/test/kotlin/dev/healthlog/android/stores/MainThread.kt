package dev.healthlog.android.stores

import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.rules.ExternalResource

/** A main thread for the stores of one test. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainThread : ExternalResource() {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    override fun before() = Dispatchers.setMain(thread)

    override fun after() {
        Dispatchers.resetMain()
        thread.close()
    }

    fun run(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }
}
