package dev.healthlog.android.screens.records

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.HealthRecordTest
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `RecordsDateFormatTests.swift`: the first day of an allergy is the same day everywhere. */
class RecordsDateFormatTests : HealthRecordTest() {
    /** Midnight in Berlin, which is still the day before in UTC. */
    private val day: Instant = Instant.parse("2026-06-09T22:00:00Z")

    @Test
    fun `a picked day is noon in UTC, and never later than now`() {
        assertEquals("2026-06-10T12:00:00Z", RecordsDateFormat.onsetInstant(forDay = day))
        assertEquals("the server refuses the future", "2026-11-30T09:41:00Z", RecordsDateFormat.onsetInstant(forDay = NOW))
        assertEquals("2026-06-10", RecordsDateFormat.onsetWireValue(forDay = day, dateOnly = true))
    }

    @Test
    fun `an unchanged day is known as such`() {
        assertTrue(RecordsDateFormat.isSameOnsetDay(storedInstant = "2026-06-10T12:00:00Z", asPickedDay = day))
        assertTrue("a server that keeps days", RecordsDateFormat.isSameOnsetDay(storedInstant = "2026-06-10", asPickedDay = day))
        assertFalse(RecordsDateFormat.isSameOnsetDay(storedInstant = "2026-06-10T12:00:00Z", asPickedDay = day.plusSeconds(86_400)))
        assertFalse("unreadable is not the same", RecordsDateFormat.isSameOnsetDay(storedInstant = "garbage", asPickedDay = day))
    }

    @Test
    fun `a field is sent only when it changed`() {
        assertEquals(RecordPatchField.Unchanged, triState(new = "a", old = "a"))
        assertEquals(RecordPatchField.Unchanged, triState<String>(new = null, old = null))
        assertEquals(RecordPatchField.Clear, triState(new = null, old = "a"))
        assertEquals(RecordPatchField.Set("b"), triState(new = "b", old = "a"))
    }
}
