package dev.healthlog.android.services

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.ServerDoseState
import dev.healthlog.android.services.MedicationReminderCompletion.ReminderEvent
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reminder of 20:00: a take at 19:20 silences it, an extra dose does not. */
class ResolvedSlotExtraDoseTests {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val evening = Instant.parse("2026-12-25T19:00:00Z")

    private fun row(at: Instant, takenAt: Instant?, status: IntakeStatus = IntakeStatus.taken, slot: Instant? = null) = MedicationIntake(
        id = "a", medicationId = "m1", scheduledAt = at, takenAt = takenAt, status = status,
        doseState = slot?.let { ServerDoseState(state = "taken", slotInstant = it) },
    )

    private fun rings(after: MedicationIntake): Boolean {
        val slots = MedicationReminderCompletion.resolvedSlots(listOf(after))
        val silenced = MedicationReminderCompletion.eventsToComplete(listOf(ReminderEvent(0, "m1", evening)), slots, berlin, berlin)
        assertEquals(silenced.isNotEmpty(), MedicationReminderCompletion.occurrenceIsResolved("m1", evening, slots, berlin, berlin))
        return silenced.isEmpty()
    }

    @Test
    fun `taken at 19-20 or skipped, it does not ring`() {
        assertFalse(rings(row(evening, evening.minusSeconds(2400))))
        assertFalse(rings(row(evening, null, IntakeStatus.skipped)))
    }

    @Test
    fun `an extra dose at 19-57 leaves it, one the server bound to the slot does not`() {
        val moment = evening.minusSeconds(180)
        assertTrue(rings(row(moment, moment)))
        assertFalse(rings(row(moment, moment, slot = evening)))
        assertFalse("entered for exactly 20:00 it is that dose", rings(row(evening, evening)))
    }

    @Test
    fun `an extra dose keeps its mark over a restart`() {
        val slot = ResolvedSlot("m1", evening, isExtra = true)
        assertEquals(60.0, hlJson.decodeFromString<ResolvedSlot>(hlJson.encodeToString(slot)).reach, 0.0)
        val old = hlJson.decodeFromString<ResolvedSlot>("""{"medicationId":"m1","scheduledAt":"2026-12-25T19:00:00Z"}""")
        assertEquals(MedicationReminderCompletion.driftTolerance, old.reach, 0.0)
    }
}
