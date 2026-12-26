package dev.healthlog.android.stores

import dev.healthlog.android.util.InMemoryUserDefaults
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `ServerCapabilitiesAfterSignInTests.swift`. That the container joins it to the start page is in [OverviewContainerTest]. */
class ServerCapabilitiesAfterSignInTests {
    private val defaults = InMemoryUserDefaults()
    private val freshness = ServerCapabilityFreshness(defaults)
    private val now = Instant.ofEpochSecond(1_795_000_000)
    private val morning = listOf("daily.morning")

    /** Counts what a pass did. [answer] null is a read that failed. */
    private inner class Pass(var answer: List<String>? = morning) {
        var reads = 0
        var reloads = 0

        /** What happens while the pages load. */
        var during: suspend () -> Unit = {}

        suspend fun comeBack(after: Long = 0, to: ServerCapabilityFreshness = freshness) = to.refreshIfStale(now.plusSeconds(after), ::read, ::reload)
        suspend fun signIn(after: Long = 0) = freshness.refreshAfterSignIn(now.plusSeconds(after), ::read, ::reload)

        private suspend fun read(): List<String>? {
            reads += 1
            yield()
            return answer
        }

        private suspend fun reload() {
            reloads += 1
            during()
        }
    }

    private fun run(test: suspend CoroutineScope.() -> Unit) = runBlocking(block = test)

    @Test
    fun `the first way back reads, a fresh read holds for an hour, another server starts over`() = run {
        assertTrue(freshness.isStale(at = now))
        assertTrue("nothing applied yet: the first read is a change", freshness.isChange(morning))
        val pass = Pass()
        pass.comeBack()
        assertFalse(freshness.isStale(at = now.plusSeconds(59 * 60)))
        assertTrue(freshness.isStale(at = now.plusSeconds(60 * 60)))
        assertTrue("a clock set back reads again", freshness.isStale(at = now.minusSeconds(60)))
        assertFalse(freshness.isChange(morning))
        assertTrue(freshness.isChange(morning + "push.device-diagnostics"))
        pass.answer = morning + "push.device-diagnostics"
        pass.signIn()
        assertFalse("another order is no change", freshness.isChange(listOf("push.device-diagnostics") + morning))
        freshness.forget()
        assertTrue(freshness.isStale(at = now))
        assertNull(freshness.readAt)
        assertNull(freshness.appliedFeatures)
    }

    @Test
    fun `a reload that was cut short is still owed`() = run {
        val loading = CompletableDeferred<Unit>()
        val cut = Pass().apply {
            during = {
                loading.complete(Unit)
                awaitCancellation()
            }
        }
        val step = launch { cut.signIn() }
        loading.await()
        step.cancelAndJoin()
        assertNull(freshness.appliedFeatures)
        assertTrue(freshness.isStale(at = now.plusSeconds(1)))
        val pass = Pass()
        pass.comeBack(after = 1)
        assertEquals(1, pass.reloads)
        assertEquals(morning.toSet(), freshness.appliedFeatures)
    }

    @Test
    fun `another server while the pages load keeps nothing of the one before`() = run {
        Pass().apply { during = { freshness.forget() } }.comeBack()
        assertNull(freshness.appliedFeatures)
        assertTrue(freshness.isStale(at = now))
    }

    @Test
    fun `two at once read once, and when that read fails the later one asks itself`() = run {
        val pass = Pass()
        listOf(launch { pass.comeBack() }, launch { pass.comeBack() }).forEach { it.join() }
        assertEquals(1 to 1, pass.reads to pass.reloads)
        freshness.forget()
        pass.answer = null
        listOf(launch { pass.comeBack() }, launch { pass.comeBack() }).forEach { it.join() }
        assertEquals("a failed read is not shared", 3, pass.reads)
    }

    @Test
    fun `a read ends with the step that asked, and is still owed`() = run {
        val asked = CompletableDeferred<Unit>()
        val step = launch {
            freshness.refreshIfStale(now, read = {
                asked.complete(Unit)
                awaitCancellation()
            }, reload = {})
        }
        asked.await()
        step.cancelAndJoin()
        assertNull(freshness.appliedFeatures)
        assertTrue(freshness.isStale(at = now))
        Pass().comeBack()
        assertEquals("nobody waits for the step that is gone", morning.toSet(), freshness.appliedFeatures)
    }

    @Test
    fun `a server updated between two starts loads the pages again, an unchanged one does not`() = run {
        val pass = Pass(listOf("medication.resolved-slots"))
        pass.comeBack()
        assertEquals(1, pass.reloads)
        val day = 86_400L
        pass.answer = listOf("medication.resolved-slots", "daily.morning")
        pass.comeBack(after = day, to = ServerCapabilityFreshness(defaults))
        assertEquals(2, pass.reloads)
        pass.answer = listOf("daily.morning", "medication.resolved-slots")
        pass.comeBack(after = 2 * day, to = ServerCapabilityFreshness(defaults))
        assertEquals("the first way back of a start always reads", 3 to 2, pass.reads to pass.reloads)
    }

    @Test
    fun `a read that failed after the sign-in is made up on the next way back`() = run {
        val pass = Pass(null)
        pass.signIn()
        assertEquals(1 to 0, pass.reads to pass.reloads)
        assertTrue(freshness.isStale(at = now))
        pass.comeBack(after = 5)
        assertEquals(2 to 0, pass.reads to pass.reloads)
        pass.answer = morning
        pass.comeBack(after = 30)
        assertEquals(3 to 1, pass.reads to pass.reloads)
        pass.comeBack(after = 60)
        assertEquals("fresh now", 3 to 1, pass.reads to pass.reloads)
    }

    @Test
    fun `a sign-in loads the pages again, one back into the same server without a network owes nothing`() = run {
        val pass = Pass()
        pass.signIn()
        assertEquals(1, pass.reloads)
        pass.answer = null
        pass.signIn(after = 60)
        assertTrue(freshness.isStale(at = now.plusSeconds(61)))
        assertEquals(morning.toSet(), freshness.appliedFeatures)
        pass.answer = morning
        pass.comeBack(after = 90)
        assertEquals("the pages were loaded with these", 1, pass.reloads)
        pass.answer = null
        pass.signIn(after = 120)
        pass.answer = morning + "push.live-activity-relay"
        pass.comeBack(after = 150)
        assertEquals(2, pass.reloads)
    }

    @Test
    fun `another server with the same features loads the pages again`() = run {
        val pass = Pass()
        pass.comeBack()
        freshness.forget()
        pass.comeBack(after = 1)
        assertEquals(2, pass.reloads)
    }
}
