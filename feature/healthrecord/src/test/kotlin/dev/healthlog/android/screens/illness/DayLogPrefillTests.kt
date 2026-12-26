package dev.healthlog.android.screens.illness

import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `DayLogPrefillTests.swift`: a day that could not be read is no empty day, and a late answer never fills the next one. */
class DayLogPrefillTests : HealthRecordTest() {
    @Test
    fun `a read that failed keeps the form from saving`() = onMain {
        val prefill = DayLogPrefill()
        assertEquals(DayLogPrefill.Outcome.Failed, prefill.load<String>(key = "2026-11-24") { error("down") })
        assertFalse(prefill.canSave)
        assertFalse(LogDaySheet.canSave(load = prefill.state, hasFever = false, feverText = ""))
    }

    @Test
    fun `an empty day and a found one can both be saved`() = onMain {
        val prefill = DayLogPrefill()
        assertEquals(DayLogPrefill.Outcome.Empty, prefill.load<String>(key = "a") { null })
        assertTrue(prefill.canSave)
        assertEquals(DayLogPrefill.Outcome.Found("row"), prefill.load(key = "a") { "row" })
        assertTrue(prefill.canSave)
    }

    @Test
    fun `the answer for the day picked before is dropped`() = onMain {
        val prefill = DayLogPrefill()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val first = async {
            prefill.load(key = "A") {
                started.complete(Unit)
                gate.await()
                "day A"
            }
        }
        started.await()
        assertEquals(DayLogPrefill.Outcome.Found("day B"), prefill.load(key = "B") { "day B" })
        gate.complete(Unit)
        assertEquals(DayLogPrefill.Outcome.Superseded, first.await())
        assertTrue(prefill.canSave)
    }

    @Test
    fun `a fever that is switched on needs a number`() {
        fun canSave(hasFever: Boolean, text: String) = LogDaySheet.canSave(load = DayLogPrefill.State.ready, hasFever = hasFever, feverText = text)
        assertFalse(canSave(true, ""))
        assertFalse(canSave(true, "abc"))
        assertTrue(canSave(true, "38.5"))
        assertTrue(canSave(true, "38,5"))
        assertTrue(canSave(false, ""))
    }

    /** `FormInputKeptTests.swift`: what was typed is not replaced by a late answer or another day. */
    @Test
    fun `another day over changes waits for the answer, without changes it is taken`() {
        val prefill = DayLogPrefill()
        val yesterday = Instant.ofEpochSecond(1_800_000_000)
        assertEquals(yesterday, prefill.pick(yesterday, isDirty = false))
        assertNull(prefill.pendingDay)
        assertNull(prefill.pick(yesterday, isDirty = true))
        assertEquals(yesterday, prefill.pendingDay)
    }

    @Test
    fun `the fields open with the day and stay shut when it could not be read`() = onMain {
        val prefill = DayLogPrefill()
        assertFalse(prefill.canEdit)
        prefill.load(key = "2026-12-24") {
            assertFalse("nothing typed before the answer", prefill.canEdit)
            1
        }
        assertTrue(prefill.canEdit)
        prefill.load<Int>(key = "2026-12-23") { throw HLError.Offline }
        assertFalse(prefill.canEdit)
    }
}
