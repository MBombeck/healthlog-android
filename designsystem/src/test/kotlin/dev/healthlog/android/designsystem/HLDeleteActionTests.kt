package dev.healthlog.android.designsystem

import dev.healthlog.android.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HLDeleteActionTests {
    @get:Rule
    val main = MainDispatcherRule()
    private var deletions = 0
    private val undoable = HLDeleteAction.undoable { deletions += 1 }
    private val confirmed = HLDeleteAction.confirmed("Delete entry?") { deletions += 1 }

    @Test
    fun `an undoable deletion asks nothing, a confirmed one asks first`() {
        assertFalse(undoable.requiresConfirmation)
        assertTrue(undoable.allowsFullSwipe)
        assertNull(undoable.question)
        assertTrue(confirmed.requiresConfirmation)
        assertFalse(confirmed.allowsFullSwipe)
        assertNotNull(confirmed.question)
    }

    @Test
    fun `a tap deletes once, also when it is two`() = runTest(main.dispatcher) {
        val runner = HLDeleteRunner()
        runner.trigger(undoable)
        runner.trigger(undoable)
        advanceUntilIdle()
        assertEquals(1, deletions)
        assertFalse(runner.isAsking)
        assertFalse(runner.isRunning)
    }

    @Test
    fun `the answer deletes once, leaving the question deletes nothing`() = runTest(main.dispatcher) {
        val runner = HLDeleteRunner()
        runner.trigger(confirmed)
        advanceUntilIdle()
        assertTrue(runner.isAsking)
        assertEquals("deleted before the answer", 0, deletions)
        runner.isAsking = false
        advanceUntilIdle()
        assertEquals(0, deletions)
        runner.trigger(confirmed)
        runner.confirm()
        advanceUntilIdle()
        assertEquals(1, deletions)
        assertFalse(runner.isAsking)
    }

    @Test
    fun `a tap while a deletion runs does nothing`() = runTest(main.dispatcher) {
        val runner = HLDeleteRunner()
        val gate = CompletableDeferred<Unit>()
        val slow = HLDeleteAction.undoable {
            deletions += 1
            gate.await()
        }
        runner.trigger(slow)
        runCurrent()
        assertTrue(runner.isRunning)
        runner.trigger(slow)
        runner.trigger(confirmed)
        assertFalse(runner.isAsking)
        assertFalse(runner.run(slow))
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, deletions)
        assertTrue(runner.run(slow))
        assertEquals("stayed locked", 2, deletions)
    }

    @Test
    fun `a sign goes with the word`() {
        assertEquals("trash", confirmed.symbol)
        assertEquals("xmark.circle", HLDeleteAction.confirmed("End this session?", word = "Revoke", symbol = "xmark.circle") {}.symbol)
    }
}
