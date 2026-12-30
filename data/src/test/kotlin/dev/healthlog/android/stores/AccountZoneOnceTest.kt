package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An account that never named a zone takes the one of the phone, once. Nobody's zone is written over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountZoneOnceTest {
    @get:Rule
    val server = TestServer()

    @After
    fun release() = HLClock.release()

    /** The writes that went out, and the zone the app then goes by. */
    private fun load(prefs: String, answer: Answer) = load(prefs) { answer }

    @Volatile
    private var duringAttempt = false

    private fun load(prefs: String, answer: () -> Answer): Pair<List<String>, String?> = runBlocking {
        HLClock.hold(Instant.parse("2026-12-24T12:00:00Z"), ZoneId.of("Asia/Tokyo"))
        server.requests.clear()
        server.answer = {
            when {
                it.method == "PUT" -> answer()
                it.url.encodedPath == "/api/user/profile" -> Answer.data("""{"username":"hermetic","timezone":"Europe/Berlin","locale":"en"}""")
                else -> Answer.data(prefs)
            }
        }
        val online = object : ReachabilityProviding {
            override val isOnlineStream = MutableStateFlow(true)
            override suspend fun isCurrentlyOnline() = true
        }
        val store = SettingsStore(
            SettingsRepository(World(server).api), InMemoryUserDefaults(), SWRCoordinator(SWRCache.makeInMemory(context), online),
            AuthenticatedSessionLeaseRegistry().apply { activate(ownerID = "hermetic-user") }, userIDProvider = { "hermetic-user" },
        )
        var zone: String? = null
        store.onProfileTimeZoneChange = { zone = it.id }
        store.load()
        server.requests.filter { it.url.encodedPath == "/api/auth/me/timezone" }.map { it.body?.utf8().orEmpty() } to zone
    }

    @Test
    fun `written once for an account without a zone, and the answer counts`() {
        val written = listOf("""{"timezone":"Asia/Tokyo","onlyIfUnset":true}""")
        val unset = """{"timezone":"Europe/Berlin","timezoneSet":false}"""
        assertEquals(written to "Asia/Tokyo", load(unset, Answer.data("""{"timezone":"Asia/Tokyo"}""")))
        assertEquals("another device was first", written to "Asia/Seoul", load(unset, Answer.data("""{"timezone":"Asia/Seoul"}""")))
        assertEquals("refused, the server's own word stands", written to "Europe/Berlin", load(unset, Answer.refusal(422, "auth.timezone")))
    }

    /** Forms wait for the attempt, so it has an end, and after it the word of the server counts. */
    @Test
    fun `without an answer the attempt ends after five seconds`() {
        // Let go once the attempt is over: a server still holding an answer does not shut down in time on a busy machine.
        val isOver = CountDownLatch(1)
        val began = System.nanoTime()
        val slow = load("""{"timezone":"Europe/Berlin","timezoneSet":false}""") {
            duringAttempt = ProfileTimeZoneBox.shared.isBeingNamed.value
            isOver.await(9, TimeUnit.SECONDS)
            Answer.data("""{"timezone":"Asia/Tokyo"}""")
        }
        val seconds = (System.nanoTime() - began) / 1e9
        isOver.countDown()
        assertEquals("Europe/Berlin", slow.second)
        assertTrue("$seconds", seconds in 4.5..8.5)
        assertTrue("forms wait meanwhile", duringAttempt)
        assertFalse(ProfileTimeZoneBox.shared.isBeingNamed.value)
    }

    @Test
    fun `an account with a zone, and a server that does not say, are left alone`() {
        for (prefs in listOf("""{"timezone":"Europe/Berlin","timezoneSet":true}""", """{"timezone":"Europe/Berlin"}""")) {
            assertEquals(prefs, emptyList<String>() to "Europe/Berlin", load(prefs, Answer(500)))
        }
    }
}
