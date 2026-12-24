package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.repositories.CycleRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.CycleGate
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stores of mood and cycle against a server on this machine, on a day that stands still. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
abstract class WellbeingStoreTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val formats = LocaleFormats.current
    protected val world by lazy { World(server) }

    @Before
    fun useMain() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun releaseMain() {
        HLClock.release()
        LocaleFormats.current = formats
        Dispatchers.resetMain()
        main.close()
    }

    protected fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    protected fun cache(): SWRCoordinator {
        val online = object : ReachabilityProviding {
            override val isOnlineStream = MutableStateFlow(true)
            override suspend fun isCurrentlyOnline() = true
        }
        return SWRCoordinator(SWRCache.makeInMemory(context), online)
    }

    protected fun cycleRepository(swr: SWRCoordinator? = null) = CycleRepository(world.api, world.outbox, swr)

    protected fun cycleStore(repository: CycleRepository = cycleRepository(), isOn: Boolean = true): CycleStore {
        val settings = SettingsStore(SettingsRepository(world.api), InMemoryUserDefaults(), cache(), AuthenticatedSessionLeaseRegistry(), userIDProvider = { "hermetic-user" })
        val modules = ModuleGate(ModuleGateRepository(world.api)).apply { apply(mapOf("cycle" to isOn)) }
        return CycleStore(repository, CycleGate(settings, modules))
    }

    /** What the server says about the cycle, with one part changed. */
    protected fun answerCycle(
        profile: String = """"rawChartMode":false,"predictionEnabled":true""",
        calendar: String = "",
        starts: List<String> = listOf("2026-08-28", "2026-09-25", "2026-10-23", "2026-11-20"),
        other: (String, String) -> Answer = { _, _ -> Answer(404) },
    ) {
        val cycles = starts.joinToString(",") { """{"id":"c-$it","startDate":"$it","isPredicted":false}""" }
        server.answer = {
            when (val path = it.url.encodedPath) {
                "/api/cycle/calendar" -> Answer.data("""{"profile":{"goal":"GENERAL_HEALTH",$profile,"cyclesObserved":4}$calendar,"days":[]}""")
                "/api/cycle/cycles" -> Answer.data("""{"cycles":[$cycles],"stats":null}""")
                "/api/cycle/profile" -> Answer.data("""{"goal":"GENERAL_HEALTH","cycleTrackingEnabled":true,$profile,"secondarySymptom":"MUCUS"}""")
                else -> other(it.method, path)
            }
        }
    }

    protected companion object {
        val now: Instant = Instant.parse("2026-11-30T09:41:00Z")
    }
}
