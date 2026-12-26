package dev.healthlog.android.services

import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The network is back and the server is not yet. */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerReturnTest {
    private val asked = mutableListOf<Long>()

    private fun TestScope.reachability(answersAfter: Long?) = Reachability(
        monitor = { it(NetworkPath(true)) },
        clock = { Instant.ofEpochMilli(currentTime) },
        dispatcher = StandardTestDispatcher(testScheduler),
    ).also {
        it.setProbe {
            asked += currentTime / 1000
            answersAfter != null && currentTime / 1000 >= answersAfter
        }
    }

    @Test
    fun `a server that answers at once is asked once`() = runTest {
        assertTrue(reachability(answersAfter = 0).awaitServer())
        assertEquals(listOf(0L), asked)
    }

    @Test
    fun `one that needs a while longer is asked again`() = runTest {
        assertTrue(reachability(answersAfter = 40).awaitServer())
        assertEquals(listOf(0L, 12L, 42L), asked)
    }

    @Test
    fun `one that is down is left alone after a few tries`() = runTest {
        assertFalse(reachability(answersAfter = null).awaitServer())
        assertEquals(listOf(0L, 12L, 42L, 102L, 222L, 522L), asked)
    }

    @Test
    fun `nobody asks once the network is gone again`() = runTest {
        val reachability = reachability(answersAfter = null)
        val waiting = launch { reachability.awaitServer() }
        testScheduler.advanceTimeBy(13_000)
        waiting.cancel()
        advanceUntilIdle()
        assertEquals(listOf(0L, 12L), asked)
    }
}
