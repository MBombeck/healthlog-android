package dev.healthlog.android.util

import java.time.Instant
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadFreshnessTests {
    private var runs = 0

    private suspend fun LoadFreshness.ask(key: String = "page", arrives: Boolean = true) = run(key, within = 300.0) {
        runs += 1
        arrives
    }

    @Test
    fun `a load that arrived stands for a while, then runs again`() = runBlocking {
        var clock = Instant.parse("2026-12-24T08:00:00Z")
        val freshness = LoadFreshness(now = { clock })
        for ((step, expected) in listOf(0L to 1, 0L to 1, 299L to 1, 2L to 2)) {
            clock = clock.plusSeconds(step)
            freshness.ask()
            assertEquals("after $step more", expected, runs)
        }
    }

    @Test
    fun `a change of the data opens it again, a cancelled load was never done`() = runBlocking {
        val freshness = LoadFreshness()
        freshness.ask()
        DataChangeEpoch.bump()
        freshness.ask()
        assertEquals(2, runs)
        launch {
            freshness.run("other") {
                currentCoroutineContext().job.cancel()
                true
            }
        }.join()
        assertFalse(freshness.isFresh("other"))
    }

    @Test
    fun `a load that failed is asked again when the page comes back`() = runBlocking {
        val freshness = LoadFreshness()
        freshness.ask(arrives = false)
        assertFalse(freshness.isFresh("page"))
        assertTrue(freshness.isOpen("page"))
        freshness.ask()
        assertTrue(freshness.isFresh("page"))
        assertFalse(freshness.isOpen("page"))
        freshness.ask()
        assertEquals(2, runs)
    }

    @Test
    fun `an answer of the server counts as arrived, a request without one does not`() {
        val answers = listOf(null, HLError.Server(404, null, ""), HLError.ModuleDisabled("timeline"), HLError.Decoding("x"))
        for (error in answers) assertTrue("$error", LoadFreshness.arrived(error))
        val open = listOf(HLError.Offline, HLError.Canceled, HLError.Server(503, null, ""))
        for (error in open) assertFalse("$error", LoadFreshness.arrived(null, error))
        assertTrue(LoadFreshness.arrived(despite = HLError.Server(403, null, "")))
        assertFalse(LoadFreshness.arrived(despite = IllegalStateException()))
    }

    @Test
    fun `the network coming back opens what was stamped without it`() {
        val network = NetworkReturn()
        val freshness = LoadFreshness(network = network)
        freshness.stamp("online")
        freshness.stamp("failed", untilNetworkReturns = true)
        network.note(online = false)
        freshness.stamp("offline")
        for (key in listOf("online", "failed", "offline")) assertTrue(key, freshness.isFresh(key))
        network.note(online = true)
        network.note(online = true)
        assertEquals("one return", 1, network.count)
        assertEquals(listOf("online"), listOf("online", "failed", "offline").filter { freshness.isFresh(it) })
    }

    @Test
    fun `a load that failed while the network came back runs once more at once`() = runBlocking {
        val network = NetworkReturn().apply { note(online = false) }
        val freshness = LoadFreshness(network = network)
        freshness.run("home") {
            runs += 1
            if (runs == 1) network.note(online = true)
            runs > 1
        }
        assertEquals(2, runs)
        assertTrue(freshness.isFresh("home"))
    }

    @Test
    fun `keys stand on their own`() {
        val freshness = LoadFreshness()
        freshness.stamp("a")
        freshness.stamp("b")
        freshness.keepOnly("b")
        assertFalse(freshness.isFresh("a"))
        assertTrue(freshness.isFresh("b"))
    }
}
