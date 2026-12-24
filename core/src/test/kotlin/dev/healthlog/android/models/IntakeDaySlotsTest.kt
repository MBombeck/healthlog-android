package dev.healthlog.android.models

import dev.healthlog.android.models.IntakeSlotAttribution.DaySlot
import dev.healthlog.android.models.IntakeSlotAttribution.DaySlots
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "No dose that day" and "nobody knows" are two answers. */
class IntakeDaySlotsTest {
    private val taken: Instant = Instant.parse("2026-12-24T07:05:00Z")
    private val open = DaySlot(Instant.parse("2026-12-24T07:00:00Z"), TimeOfDay(hour = 8, minute = 0))

    private fun write(slots: DaySlots, skipped: Boolean = false): IntakeFormWrite {
        val attribution = IntakeSlotAttribution.resolve(takenAt = taken, daySlots = slots, skipped = skipped, countNear = true)
        return IntakeFormWrite(attribution, taken, skipped = skipped, dose = "10 mg", configuredDose = "10 mg")
    }

    @Test
    fun `not known names no slot and no extra dose`() {
        for (slots in listOf(DaySlots.Unknown, DaySlots.Loading)) {
            val write = write(slots)
            assertEquals(null to null, write.scheduledFor to write.forceSlotInstant)
            assertFalse("$slots", write.extraDose)
        }
    }

    @Test
    fun `a day without an open dose makes it an extra one`() = assertTrue(write(DaySlots.Known(emptyList())).extraDose)

    @Test
    fun `an open dose is named`() {
        val write = write(DaySlots.Known(listOf(open)))
        assertEquals(open.instant, write.scheduledFor)
        assertFalse(write.extraDose)
    }

    /** A skip that names no dose must not be turned into anything else. */
    @Test
    fun `a skip needs the dose it skips`() {
        fun attribution(slots: DaySlots) = IntakeSlotAttribution.resolve(takenAt = taken, daySlots = slots, skipped = true, countNear = true)
        assertEquals(IntakeSlotAttribution.Unresolved, attribution(DaySlots.Unknown))
        assertEquals(IntakeSlotAttribution.NoSlot, attribution(DaySlots.Known(emptyList())))
        assertTrue(attribution(DaySlots.Known(listOf(open))) is IntakeSlotAttribution.Skip)
    }
}
