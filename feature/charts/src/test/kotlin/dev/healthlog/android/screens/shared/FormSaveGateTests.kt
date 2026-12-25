package dev.healthlog.android.screens.shared

import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FormSaveGateTests {
    @Test
    fun `a failed save keeps the sheet open and holds the error`() = runTest {
        val gate = FormSaveGate()
        assertFalse(gate.submit { HLError.Server(422, "VALIDATION", "Nope") })
        assertEquals(HLError.Server(422, "VALIDATION", "Nope"), gate.error)
        assertFalse(gate.isSaving)
        gate.clearError()
        assertNull(gate.error)
    }

    @Test
    fun `a saved entry lets the sheet close and clears an earlier error`() = runTest {
        val gate = FormSaveGate()
        gate.submit { HLError.Offline }
        assertTrue(gate.submit { null })
        assertNull(gate.error)
    }

    @Test
    fun `a second tap while the first save runs saves once`() = runTest {
        val gate = FormSaveGate()
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val first = async {
            gate.submit {
                runs += 1
                release.await()
                null
            }
        }
        runCurrent()
        assertTrue(gate.isSaving)
        assertFalse(gate.submit { runs += 1; null })
        release.complete(Unit)
        assertTrue(first.await())
        assertEquals(1, runs)
        assertNull(gate.error)
    }
}
