package dev.healthlog.android.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a load changes itself does not make it stale. What somebody else changes meanwhile does. */
class LoadFreshnessOwnBumpsTests {
    /** `Task.detached`: knows nothing of who started it. */
    private suspend fun detached(body: suspend () -> Unit) = CoroutineScope(Dispatchers.Default).launch { body() }.join()

    @Test
    fun `a change by somebody else during the load opens it again`() = runBlocking {
        val freshness = LoadFreshness()
        var runs = 0
        freshness.run("chart") {
            runs += 1
            detached { DataChangeEpoch.bump() }
            true
        }
        assertFalse("the load did not read what changed while it ran", freshness.isFresh("chart"))
        freshness.run("chart") {
            runs += 1
            true
        }
        assertEquals(2, runs)
    }

    @Test
    fun `a change the load made itself does not`() = runBlocking {
        val freshness = LoadFreshness()
        var runs = 0
        freshness.run("steps") {
            runs += 1
            DataChangeEpoch.bump()
            // On another thread, but part of the load.
            withContext(Dispatchers.Default) { DataChangeEpoch.bump() }
            true
        }
        assertTrue(freshness.isFresh("steps"))
        freshness.run("steps") {
            runs += 1
            true
        }
        assertEquals(1, runs)
    }

    @Test
    fun `detached work counts as the load's own when it carries the owner`() = runBlocking {
        val freshness = LoadFreshness()
        freshness.run("energy") {
            val owner = DataChangeEpoch.ownBumps
            detached { DataChangeEpoch.withOwnBumps(owner) { DataChangeEpoch.bump() } }
            true
        }
        assertTrue(freshness.isFresh("energy"))
    }

    @Test
    fun `an outer load hears the changes of a load it waits for`() = runBlocking {
        val outer = LoadFreshness()
        val inner = LoadFreshness()
        outer.run("page") {
            inner.run("card") {
                DataChangeEpoch.bump()
                true
            }
            true
        }
        assertTrue(outer.isFresh("page"))
        assertTrue(inner.isFresh("card"))
    }

    @Test
    fun `a change after the load stays a change`() = runBlocking {
        val freshness = LoadFreshness()
        freshness.run("page") { true }
        DataChangeEpoch.bump()
        assertFalse(freshness.isFresh("page"))
    }
}
