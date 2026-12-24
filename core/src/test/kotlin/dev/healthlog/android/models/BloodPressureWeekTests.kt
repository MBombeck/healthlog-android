package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodPressureWeekTests {
    private fun week(status: String = "active", nextStep: String = STEP, reason: String = "day_one", state: String = "one") = hlJson.decodeFromString<BloodPressureWeek>(
        """{"id":"w1","status":"$status","plannedDays":7,"dayIndexToday":1,"timeZone":"Europe/Berlin","days":[{"day":"2026-12-24","dayIndex":1,
            "morning":{"state":"$state","readings":[{"measurementId":"m1","at":"2026-12-24T06:30:00Z","systolic":128,"diastolic":82,"pulse":null,"counted":false,"reason":"$reason"}]},
            "evening":{"state":"upcoming","readings":[]}}],
            "progress":{"countedReadings":0,"plannedReadings":24},
            "summary":{"overall":{"systolic":null,"diastolic":null},"morning":{},"evening":{},"minReadings":12,"reference":{"systolic":135,"diastolic":85,"citationId":"esh-2021-hbpm-position"}},
            "nextStep":$nextStep}""",
    )

    @Test
    fun `a running week says what is next until its moment is over`() {
        val week = week()
        assertTrue(week.isShown && week.hasReadings)
        assertEquals(BloodPressureWeek.Reading.Reason.dayOne, week.days.single().slot(BloodPressureWeek.Part.morning).readings.single().reason)
        assertNull("no mean before twelve readings", week.summary.overall.systolic)
        assertNotNull(week.dueStep(at = Instant.parse("2026-12-24T06:35:00Z")))
        assertNull(week.dueStep(at = Instant.parse("2026-12-24T07:00:00Z")))
        assertNull(week(status = "completed").dueStep(at = Instant.parse("2026-12-24T06:35:00Z")))
    }

    @Test
    fun `words of a later server cost nothing but themselves`() {
        assertEquals(BloodPressureWeek.Reading.Reason.other, week(reason = "new_reason").days.single().morning.readings.single().reason)
        assertEquals(BloodPressureWeek.Slot.State.upcoming, week(state = "paused").days.single().morning.state)
        assertNull("a step nobody knows is none", week(nextStep = """{"kind":"breathe","slot":"morning","after":"2026-12-24T06:31:00Z"}""").nextStep)
        assertNull(week(nextStep = """{"kind":"second_reading","slot":"noon","after":"2026-12-24T06:31:00Z"}""").nextStep)
        assertFalse("a week in a state nobody knows is not shown as a running one", week(status = "paused").isShown)
    }

    @Test
    fun `a week begins in the morning and the evening hours the server takes`() {
        assertEquals("""{"startDay":"today","morningHour":7,"eveningHour":19,"reminders":true}""", hlJson.encodeToString(BloodPressureWeekStart.serializer(), BloodPressureWeekStart()))
        assertEquals(4 to 11, BloodPressureWeekStart.morningHours.let { it.first() to it.last() })
        assertEquals(18 to 23, BloodPressureWeekStart.eveningHours.let { it.first() to it.last() })
    }

    private companion object {
        const val STEP = """{"kind":"second_reading","slot":"morning","after":"2026-12-24T06:31:00Z","until":"2026-12-24T07:00:00Z"}"""
    }
}
