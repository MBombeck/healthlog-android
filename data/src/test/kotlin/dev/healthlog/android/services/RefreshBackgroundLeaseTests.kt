package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.BackgroundExecutionLeasing
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The server spends the token with the call, so what it answers must be stored. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RefreshBackgroundLeaseTests {
    @get:Rule
    val server = TestServer()

    private val rotated = Answer.data(listOf("token" to "bearer-2", "refreshToken" to "refresh-2").joinToString(",", "{", "}") { (key, value) -> "\"$key\":\"$value\"" })

    private class Lease(val grants: Boolean) : BackgroundExecutionLeasing {
        val names = mutableListOf<String>()
        override suspend fun <T : Any> withLease(named: String, body: suspend () -> T): T? {
            names += named
            return if (grants) body() else null
        }
    }

    @Test
    fun `the lease is taken before the call`() = runBlocking {
        server.answer = { rotated }
        val world = World(server)
        val lease = Lease(grants = true)
        assertEquals(RefreshOutcome.refreshed, AuthService(world.api, world.keychain, lease).refresh())
        assertEquals(listOf("auth.refresh"), lease.names)
        assertEquals("refresh-2", world.keychain.getString(KeychainKey.refreshToken))
    }

    @Test
    fun `without a lease nothing is sent and the session stays`() = runBlocking {
        val world = World(server)
        assertEquals(RefreshOutcome.transient, AuthService(world.api, world.keychain, Lease(grants = false)).refresh())
        assertEquals(emptyList<String>(), server.asked)
        assertEquals("refresh-1", world.keychain.getString(KeychainKey.refreshToken))
    }

    @Test
    fun `whoever gives up waiting does not lose the new pair`() = runBlocking {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.answer = {
            arrived.countDown()
            release.await()
            rotated
        }
        val world = World(server)
        val caller = launch(Dispatchers.Default, CoroutineStart.DEFAULT) { world.auth.refresh() }
        while (arrived.count > 0) delay(5)
        caller.cancel()
        release.countDown()
        withTimeout(5_000) { while (world.keychain.getString(KeychainKey.refreshToken) != "refresh-2") delay(5) }
    }
}
