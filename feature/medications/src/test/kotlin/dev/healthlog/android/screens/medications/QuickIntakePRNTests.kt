package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.testing.AppWords
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the quick sheet offers: due doses first, then medication taken as needed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickIntakePRNTests {
    @get:Rule
    val words = AppWords()

    private val now = Instant.parse("2026-11-30T09:41:00Z")
    private val planned = Medication(id = "daily", name = "Substanz A", dose = "5 mg", schedule = MedicationSchedule(listOf(TimeOfDay(hour = 8, minute = 0))))
    private val asNeeded = Medication(id = "prn", name = "Substanz B", dose = "400 mg", schedule = MedicationSchedule(emptyList<ScheduleEntry>()), asNeeded = true)

    private fun dose(id: String, minutes: Long, status: IntakeStatus = IntakeStatus.pending, of: String = planned.id) =
        MedicationIntake(id = id, medicationId = of, scheduledAt = now.plusSeconds(minutes * 60), takenAt = null, status = status)

    private fun offered(medications: List<Medication>, vararg doses: MedicationIntake) = MedicationQuickIntakeOptions.resolve(medications, doses.toList(), now, ZoneOffset.UTC)

    @Test
    fun `a medication taken as needed can be chosen, an archived one cannot`() {
        val options = offered(listOf(asNeeded, asNeeded.copy(id = "old", active = false)))
        assertEquals(listOf("prn"), options.asNeeded.map { it.id })
        assertTrue(!options.isEmpty && offered(listOf(asNeeded.copy(active = false))).isEmpty)
    }

    @Test
    fun `due is what is open and past its time, the oldest first`() {
        val options = offered(
            listOf(planned, asNeeded),
            dose("late", -30), dose("later", -120), dose("taken", -120, IntakeStatus.taken), dose("skipped", -30, IntakeStatus.skipped),
            dose("coming", 60), dose("gone", -30, of = "archived"),
        )
        assertEquals(listOf("later", "late"), options.due.map { it.id })
        assertEquals(listOf("coming"), options.later.map { it.id })
    }

    @Test
    fun `nothing due yet is told apart from nothing at all`() {
        assertEquals("meds.quick.empty.notYet", MedicationQuickIntakeSheet.emptyNoteKey(offered(listOf(planned), dose("coming", 60))))
        assertEquals("meds.quick.empty.title", MedicationQuickIntakeSheet.emptyNoteKey(offered(listOf(planned))))
    }

    @Test
    fun `a choice is the dose, whatever its medication reads as by now`() {
        val same = dose("same", 0)
        val option = IntakeOption(same, planned)
        assertEquals(option, IntakeOption(same, planned.copy(name = "Renamed")))
        assertTrue(option.scheduledTimeString, "41" in option.scheduledTimeString)
    }
}
