package dev.healthlog.android.models

import dev.healthlog.android.models.IntakeSlotAttribution.DaySlot
import dev.healthlog.android.models.IntakeSlotAttribution.DaySlots
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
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

    private val berlin = Calendar(ZoneId.of("Europe/Berlin"))
    private fun at(time: String): Instant = LocalDateTime.parse(time).atZone(berlin.timeZone).toInstant()

    /** What goes out for a dose entered at [taken], of the open doses [open] the server lists around that day. */
    private fun sent(taken: String, vararg open: String, createdAt: String? = null): String {
        val (from, to) = IntakeSlotAttribution.window(at(taken), berlin)
        val slots = open.map { DaySlot(at(it), TimeOfDay(hour = 0, minute = 0)) }.filter { it.instant in from..to }
        val near = IntakeSlotAttribution.inReach(slots, at(taken), berlin)
        val found = IntakeSlotAttribution.resolve(at(taken), DaySlots.Known(near), skipped = false, countNear = true, createdAt = createdAt?.let(::at))
        val write = IntakeFormWrite(found, at(taken), skipped = false, dose = "", configuredDose = "")
        fun word(instant: Instant?) = instant?.atZone(berlin.timeZone)?.toLocalDateTime()
        return if (write.extraDose) "extra" else write.scheduledFor?.let { "scheduledFor ${word(it)}" } ?: "force ${word(write.forceSlotInstant)}"
    }

    /** The table of the contract on entering a dose, section 4, over midnight. */
    @Test
    fun `a dose may be the one of last evening or of the coming night`() {
        assertEquals("scheduledFor 2026-12-24T23:30", sent("2026-12-25T00:10", "2026-12-24T23:30", "2026-12-25T08:00"))
        assertEquals("scheduledFor 2026-12-25T00:00", sent("2026-12-24T23:50", "2026-12-25T00:00"))
        assertEquals("last evening's was taken, and 08:00 is too far ahead", "extra", sent("2026-12-25T00:10", "2026-12-25T08:00"))
        assertEquals("of another day only what is six hours off at most", "extra", sent("2026-12-25T06:00", "2026-12-24T23:30"))
        assertEquals("force 2026-12-24T23:30", sent("2026-12-25T05:30", "2026-12-24T23:30"))
    }

    @Test
    fun `an open one of the past goes first, however late, and one to come only when it is due and nearer`() {
        assertEquals("force 2026-12-25T08:00", sent("2026-12-25T14:30", "2026-12-25T08:00", "2026-12-25T18:00"))
        assertEquals("scheduledFor 2026-12-25T18:00", sent("2026-12-25T17:10", "2026-12-25T08:00", "2026-12-25T18:00"))
        assertEquals("force 2026-12-25T18:00", sent("2026-12-25T12:10", "2026-12-25T18:00"))
        assertEquals("extra", sent("2026-12-25T11:50", "2026-12-25T18:00"))
    }

    /** `earlierSlots`: what was planned before the medication was entered. */
    @Test
    fun `a slot from before the medication was entered counts for a time before that, and comes second after it`() {
        assertEquals("scheduledFor 2026-12-25T12:00", sent("2026-12-25T12:05", "2026-12-25T12:00", "2026-12-25T18:00", createdAt = "2026-12-25T16:00"))
        assertEquals("force 2026-12-25T18:00", sent("2026-12-25T16:05", "2026-12-25T08:00", "2026-12-25T18:00", createdAt = "2026-12-25T16:00"))
        assertEquals("force 2026-12-25T08:00", sent("2026-12-25T16:05", "2026-12-25T08:00", createdAt = "2026-12-25T16:00"))
    }

    /** Six hours are six hours, also in the night the clocks change. */
    @Test
    fun `the doses are read from six hours before the day to six hours after it`() {
        for ((day, hours) in listOf("2026-12-25" to 24L, "2026-03-29" to 23L, "2026-10-25" to 25L)) {
            val (from, to) = IntakeSlotAttribution.window(at("${day}T12:00"), berlin)
            assertEquals(day, at("${day}T00:00").minusSeconds(6 * 3600), from)
            assertEquals(day, at("${day}T00:00").plusSeconds((hours + 6) * 3600 - 1), to)
        }
    }

    /** A skip that names no dose must not be turned into anything else. */
    @Test
    fun `a skip needs the dose it skips`() {
        fun attribution(slots: DaySlots) = IntakeSlotAttribution.resolve(takenAt = taken, daySlots = slots, skipped = true, countNear = true)
        assertEquals(IntakeSlotAttribution.NoSlot, attribution(DaySlots.Unknown))
        assertEquals(IntakeSlotAttribution.NoSlot, attribution(DaySlots.Known(emptyList())))
        assertTrue(attribution(DaySlots.Known(listOf(open))) is IntakeSlotAttribution.Skip)
    }
}
