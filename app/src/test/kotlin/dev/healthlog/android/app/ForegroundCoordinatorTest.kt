package dev.healthlog.android.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ExportStore
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Coming back after a while, with the page of the medications still open. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ForegroundCoordinatorTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val server = MockWebServer()
    private val morning = Instant.parse("2026-12-23T07:00:00Z")

    /** Set: requests wait for it, and then nobody answers. */
    @Volatile
    private var tunnel: CountDownLatch? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                tunnel?.await(30, TimeUnit.SECONDS)
                val data = when (request.url.encodedPath) {
                    "/api/medications" -> """[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[{"windowStart":"08:00","timesOfDay":["08:00"]}]}]"""
                    "/api/medications/intake" -> """[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T07:00:00.000Z","status":"pending"}]"""
                    else -> "{}"
                }
                val code = if (tunnel == null) 200 else 503
                return MockResponse.Builder().code(code).setHeader("Content-Type", "application/json").body("""{"data":$data,"error":null}""").build()
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        tunnel?.countDown()
        server.close()
        HLClock.release()
        Bundle.main = Bundle()
        Dispatchers.resetMain()
        main.close()
    }

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(1000) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what")
    }

    @Test
    fun `an old dose state rests until the server answers, and says its age when it does not`() = runBlocking {
        withContext(Dispatchers.Main) {
            HLClock.hold(morning, ZoneId.of("Europe/Berlin"))
            val context = ApplicationProvider.getApplicationContext<Context>()
            val keychain = InMemoryKeychain(
                mapOf(
                    KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1",
                    KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1",
                ),
            )
            val container = AppContainer(
                environment = AppEnvironment.resolve(keychain), keychain = keychain, defaults = InMemoryUserDefaults(), networkPathMonitor = { it(true) },
                openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) },
                webAuthenticationDriver = null,
            )
            container.activateStoredSession()
            val store = container.medicationsStore
            store.load()
            waitUntil("the doses are there") { store.todayIntakes.isNotEmpty() && !store.isLoading }
            assertFalse(store.isDoseStateUnconfirmed)
            assertNull(store.doseStateAsOfLabel)

            // Ten minutes in the pocket, and no network on the way back.
            HLClock.hold(morning.plusSeconds(600), ZoneId.of("Europe/Berlin"))
            tunnel = CountDownLatch(1)
            ForegroundCoordinator(container).begin()
            waitUntil("the buttons rest") { store.isDoseStateUnconfirmed }
            tunnel?.countDown()
            waitUntil("the age is said") { !store.isDoseStateUnconfirmed && store.doseStateAsOfLabel != null }
            assertNotNull(store.doseStateAsOfLabel)
        }
    }

    @Test
    fun `an old export goes when the app comes back, a fresh one stays`() = runBlocking {
        withContext(Dispatchers.Main) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val directory = ExportStore.defaultDirectory.apply { mkdirs() }
            val old = File(directory, "healthlog-measurements-2026-12-22.csv").apply { writeText("a") }
            old.setLastModified(HLClock.now().minusSeconds(25 * 60 * 60).toEpochMilli())
            val fresh = File(directory, "healthlog-mood-2026-12-23.csv").apply { writeText("a") }
            try {
                val container = AppContainer(
                    environment = AppEnvironment.resolve(InMemoryKeychain()), keychain = InMemoryKeychain(), defaults = InMemoryUserDefaults(), networkPathMonitor = { it(true) },
                    openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) },
                    webAuthenticationDriver = null,
                )
                ForegroundCoordinator(container).begin()
                waitUntil("the old file is gone") { !old.exists() }
                assertTrue(fresh.exists())
            } finally {
                ExportStore.removeFiles()
            }
        }
    }
}
