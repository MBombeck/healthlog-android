package dev.healthlog.android.models

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.refreshReminderThresholds
import dev.healthlog.android.repositories.reminderThresholdsFreshFor
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From when on a dose is late: the choice of the operator, the numbers of the web without one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationReminderThresholdsTests {
    @get:Rule
    val server = TestServer()

    private val zone = ZoneId.of("Europe/Berlin")
    private val defaults = InMemoryUserDefaults()
    private val custom = MedicationReminderThresholds(lateMinutes = 30, missedMinutes = 90)

    /** Due from seven to eight in the evening, and not taken. */
    private val medication = Medication(
        id = "med-303",
        name = "Lisinopril",
        dose = "5 mg",
        schedule = MedicationSchedule(
            entries = listOf(
                ScheduleEntry(
                    cadence = Cadence.Daily, timesOfDay = listOf(TimeOfDay(hour = 19, minute = 0)),
                    windowStart = TimeOfDay(hour = 19, minute = 0), windowEnd = TimeOfDay(hour = 20, minute = 0),
                ),
            ),
        ),
        todayEventCount = 0,
    )

    private fun status(hour: Int, minute: Int, thresholds: MedicationReminderThresholds) = MedicationWindowStatus.reduce(
        medication, now = LocalDate.of(2026, 5, 20).atTime(hour, minute).atZone(zone).toInstant(), timeZone = zone, thresholds = thresholds,
    )

    @Test
    fun `other thresholds move the borders of late and very late`() {
        assertEquals("20 minutes past the end are inside 30", MedicationWindowStatus.late, status(20, 20, custom))
        assertEquals("60 minutes are past late and inside missed", MedicationWindowStatus.veryLate, status(21, 0, custom))
        assertNull("100 minutes are past missed", status(21, 40, custom))
        val standard = MedicationReminderThresholds.standard
        assertEquals(
            listOf(MedicationWindowStatus.late, MedicationWindowStatus.late, MedicationWindowStatus.veryLate),
            listOf(status(21, 0, standard), status(21, 40, standard), status(22, 30, standard)),
        )
    }

    @Test
    fun `nothing stored is the default, and another server starts there again`() {
        assertEquals(MedicationReminderThresholds.standard, MedicationReminderThresholds.current(defaults))
        assertEquals(120 to 240, MedicationWindowStatus.defaultLateMinutes to MedicationWindowStatus.defaultMissedMinutes)
        MedicationReminderThresholds.record(lateMinutes = 30, missedMinutes = 90, defaults = defaults)
        assertEquals(custom, MedicationReminderThresholds.current(defaults))
        MedicationReminderThresholds.forget(defaults)
        assertEquals(MedicationReminderThresholds.standard, MedicationReminderThresholds.current(defaults))
    }

    @Test
    fun `a missing or broken side has its own default`() {
        val cases = listOf((null to 90) to (120 to 90), (30 to null) to (30 to 240), (0 to 90) to (120 to 90), (30 to 5000) to (30 to 240))
        for ((sent, expected) in cases) {
            MedicationReminderThresholds.record(lateMinutes = 45, missedMinutes = 100, defaults = defaults)
            MedicationReminderThresholds.record(lateMinutes = sent.first, missedMinutes = sent.second, defaults = defaults)
            assertEquals("$sent", expected, MedicationReminderThresholds.current(defaults).let { it.lateMinutes to it.missedMinutes })
        }
    }

    private fun repository(): MedicationsRepository = World(server).let { MedicationsRepository(it.api, it.outbox, capabilityDefaults = defaults) }

    @Test
    fun `the answer is kept, and asked for once in six hours`() = runBlocking {
        server.answer = { Answer.data("""{"lateMinutes":30,"missedMinutes":90,"lowStockRunwayDays":7,"reorderLeadDays":null}""") }
        val repo = repository()
        val now = Instant.ofEpochSecond(1_800_000_000)
        repo.refreshReminderThresholds(now)
        assertEquals(custom, MedicationReminderThresholds.current(defaults))
        repo.refreshReminderThresholds(now.plusSeconds(60))
        assertEquals(listOf("GET /api/settings/reminder-thresholds"), server.asked)
        repo.refreshReminderThresholds(now.addingTimeInterval(MedicationsRepository.reminderThresholdsFreshFor + 1))
        assertEquals(2, server.asked.size)
    }

    @Test
    fun `a server without the route changes nothing`() = runBlocking {
        val repo = repository()
        repo.refreshReminderThresholds()
        repo.refreshReminderThresholds()
        assertEquals(1, server.asked.size)
        assertEquals(MedicationReminderThresholds.standard, MedicationReminderThresholds.current(defaults))
    }
}
