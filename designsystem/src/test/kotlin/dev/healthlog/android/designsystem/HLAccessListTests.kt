package dev.healthlog.android.designsystem

import dev.healthlog.android.designsystem.HLAccessList.Phase
import dev.healthlog.android.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HLAccessListTests {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `placeholders for the first read, one line for an answer without entries, known rows through a reload`() {
        assertEquals(listOf(Phase.loading, Phase.empty), listOf(true, false).map { HLAccessList.phase(isEmpty = true, isLoading = it) })
        assertEquals(listOf(Phase.rows, Phase.rows), listOf(true, false).map { HLAccessList.phase(isEmpty = false, isLoading = it) })
    }

    @Test
    fun `while one way ends the access, no other way asks or ends it again`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val runner = HLDeleteRunner()
        val action = HLDeleteAction.confirmed("Revoke this token?") {
            runs += 1
            gate.await()
        }
        runner.trigger(action)
        runner.confirm()
        runCurrent()
        assertTrue(HLAccessRow.isEnding(isRevoking = false, isRunning = runner.isRunning))
        runner.trigger(action)
        assertFalse("no second question while the first answer is carried out", runner.isAsking)
        runner.confirm()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, runs)
        assertFalse(HLAccessRow.isEnding(isRevoking = false, isRunning = runner.isRunning))
        assertTrue("a store that knows says so", HLAccessRow.isEnding(isRevoking = true, isRunning = false))
    }

    @Test
    fun `the touch that ends a pull on the row is no tap on the sign`() {
        val runner = HLDeleteRunner()
        val action = HLDeleteAction.confirmed("Revoke this token?") {}
        runner.trigger(action, endsSwipe = true)
        assertFalse(runner.isAsking)
        runner.trigger(action)
        assertTrue(runner.isAsking)
    }
}
