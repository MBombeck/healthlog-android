package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.tiles.VorsorgeNextDue
import dev.healthlog.android.util.Calendar
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which reminder the start page names, and what a tap on it measures. */
class VorsorgeNextDueTests : RuleTest() {
    private val calendar = Calendar(berlin)
    private fun row(id: String, due: Instant?, enabled: Boolean = true, type: String? = "WEIGHT") = MeasurementReminderRow(
        id = id, label = "Reminder $id", measurementType = type, intervalDays = 30, rrule = null, endsOn = null, origin = MeasurementReminderRow.Origin.vorsorge,
        notifyHour = 9, location = null, nextDueAt = due, lastSatisfiedAt = null, enabled = enabled,
    )

    private fun inDays(days: Long) = now.plusSeconds(days * 86_400)

    @Test
    fun `the next is the soonest that is on and has a day`() {
        assertNull(VorsorgeNextDue.nextDue(emptyList()))
        val rows = listOf(row("later", inDays(9)), row("soon", inDays(2)), row("off", inDays(1), enabled = false), row("undated", null))
        assertEquals("soon", VorsorgeNextDue.nextDue(rows)?.id)
        assertNull(VorsorgeNextDue.nextDue(rows.drop(2)))
    }

    @Test
    fun `due now is what falls on today or before it`() {
        fun now(vararg rows: MeasurementReminderRow) = VorsorgeNextDue.nextDueNow(rows.toList(), now, calendar)?.id
        assertNull(now(row("upcoming", inDays(5))))
        assertEquals("today", now(row("today", now.plusSeconds(7200))))
        assertEquals("more", now(row("upcoming", inDays(10)), row("less", inDays(-1)), row("more", inDays(-5))))
        assertNull(now(row("off", inDays(-2), enabled = false), row("undated", null)))
    }

    @Test
    fun `an ask of preventive care goes straight to its reminder, a visit to the list`() {
        val rows = listOf(row("due", inDays(-1)))
        assertEquals("due", VorsorgeNextDue.frontDoorReminder("preventive_care", rows, now, calendar)?.id)
        assertNull(VorsorgeNextDue.frontDoorReminder("upcoming_visit", rows, now, calendar))
    }

    @Test
    fun `a reminder opens the form of its value, a text of one's own none`() {
        val kinds = mapOf(
            "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure, "WEIGHT" to MetricKind.weight, "PULSE" to MetricKind.pulse, "BLOOD_GLUCOSE" to MetricKind.glucose,
            "WAIST_CIRCUMFERENCE" to MetricKind.waistCircumference, "MUSCLE_MASS" to null, "SOME_FUTURE_TYPE" to null, "" to null, null to null,
        )
        assertEquals(kinds, kinds.mapValues { VorsorgeNextDue.prefillKind(it.key) })
    }
}
