package dev.healthlog.android.screens.cycle

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Transferred from HealthLogTests/Screens/DayLogPrefillTests.swift: a day that
 * could not be read is no empty day, and a late answer for the day before never
 * fills the one that is chosen now. The fever is a matter of the illness log.
 */
class DayLogPrefillTests {
    private val prefill = DayLogPrefill()

    @Test
    fun failedReadBlocksSave() = runBlocking {
        assertEquals(DayLogPrefill.Outcome.Failed, prefill.load<String>(key = "2026-11-24") { throw IOException("down") })
        assertFalse(prefill.canSave)
    }

    @Test
    fun answeredReadAllowsSave() = runBlocking {
        assertEquals(DayLogPrefill.Outcome.Empty, prefill.load<String>(key = "a") { null })
        assertTrue(prefill.canSave)
        assertEquals(DayLogPrefill.Outcome.Found("row"), prefill.load(key = "a") { "row" })
        assertTrue(prefill.canSave)
    }

    @Test
    fun lateAnswerIsDropped() = runBlocking {
        val gate = CompletableDeferred<String>()
        val first = async(start = CoroutineStart.UNDISPATCHED) { prefill.load(key = "A") { gate.await() } }
        assertEquals(DayLogPrefill.Outcome.Found("day B"), prefill.load(key = "B") { "day B" })
        gate.complete("day A")
        assertEquals(DayLogPrefill.Outcome.Superseded, first.await())
        assertTrue(prefill.canSave)
    }
}
