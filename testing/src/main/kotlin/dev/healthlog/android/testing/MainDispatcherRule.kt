package dev.healthlog.android.testing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
