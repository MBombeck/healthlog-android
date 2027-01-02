package dev.healthlog.android.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ExportStore
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.testing.letGoOfMainThread
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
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

    /** What the server has of the mood. */
    @Volatile
    private var moods = """{"id":"mood-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-12-22T18:00:00.000Z"}"""

    /** Set: requests wait for it, and then nobody answers. */
    @Volatile
    private var tunnel: CountDownLatch? = null
    private val asked = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += "${request.method} ${request.url.encodedPath}"
                tunnel?.await(30, TimeUnit.SECONDS)
                val data = when (request.url.encodedPath) {
                    "/api/medications" -> """[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[{"windowStart":"08:00","timesOfDay":["08:00"]}]}]"""
                    "/api/medications/intake" -> """[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T07:00:00.000Z","status":"pending"}]"""
                    "/api/mood-entries" -> """{"entries":[$moods],"meta":{"total":1,"limit":500,"offset":0}}"""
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
        letGoOfMainThread()
        main.close()
    }

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(1000) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what")
    }

    private fun container(): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(
            mapOf(
                KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1",
                KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1",
            ),
        )
        return AppContainer(
            environment = AppEnvironment.resolve(keychain), keychain = keychain, defaults = InMemoryUserDefaults(), networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
        ).apply { activateStoredSession() }
    }

    /** From `ForegroundPassPlan.swift`: every member whose area is here. */
    @Test
    fun `coming back asks for the doses, the start page, the day and the coach`() = runBlocking {
        withContext(Dispatchers.Main) {
            ForegroundCoordinator(container()).begin()
            for (path in listOf("medications", "dashboard/summary", "daily/digest", "insights/comprehensive", "insights/coach/nudge-status")) {
                waitUntil("$path, asked were $asked") { "GET /api/$path" in asked }
            }
            assertFalse("nobody agreed to a briefing", asked.any { "/api/insights/generate" in it })
        }
    }

    /** Else yesterday's mood stands on its page as the one of today, and one from the web is missing. */
    @Test
    fun `a mood recorded elsewhere is there after the way back, but not asked for within a minute`() = runBlocking {
        withContext(Dispatchers.Main) {
            HLClock.hold(morning, ZoneId.of("Europe/Berlin"))
            val container = container()
            val store = container.moodStore
            store.load()
            assertEquals(listOf("mood-1"), store.entries.map { it.id })
            moods = """{"id":"mood-2","mood":"OKAY","tags":[],"moodLoggedAt":"2026-12-23T07:00:00.000Z"}"""
            val foreground = ForegroundCoordinator(container)
            HLClock.hold(morning.plusSeconds(30), ZoneId.of("Europe/Berlin"))
            val asked = askedForMoods()
            store.revalidateIfStale()
            assertEquals(asked, askedForMoods())
            HLClock.hold(morning.plusSeconds(600), ZoneId.of("Europe/Berlin"))
            foreground.begin()
            waitUntil("the mood of the web is there") { store.entries.map { it.id } == listOf("mood-2") }
        }
    }

    private fun askedForMoods() = asked.count { it == "GET /api/mood-entries" }

    @Test
    fun `an old dose state rests until the server answers, and says its age when it does not`() = runBlocking {
        withContext(Dispatchers.Main) {
            HLClock.hold(morning, ZoneId.of("Europe/Berlin"))
            val container = container()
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
                    environment = AppEnvironment.resolve(InMemoryKeychain()), keychain = InMemoryKeychain(), defaults = InMemoryUserDefaults(), networkPathMonitor = { it(NetworkPath(true)) },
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
