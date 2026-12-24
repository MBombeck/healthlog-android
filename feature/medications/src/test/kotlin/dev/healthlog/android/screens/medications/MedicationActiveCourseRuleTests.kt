package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWindowStatus
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.needsScheduleFromAppleHealth
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun decoded(json: String): Medication = hlJson.decodeFromString(MedicationWireDTO.serializer(), json).toDomain()

/** A medication is active while its switch is on and its course has not ended. */
class MedicationActiveCourseRuleTests {
    private fun row(active: Boolean = true, courseStatus: String?): Medication {
        val course = courseStatus?.let { ""","courseStatus":"$it"""" }.orEmpty()
        return decoded(
            """{"id":"med-1","name":"Amoxicillin","dose":"500 mg","active":$active,"notificationsEnabled":true,
                "schedules":[{"windowStart":"08:00","timesOfDay":["08:00","20:00"],"scheduleType":"SCHEDULED"}]$course}""",
        )
    }

    @Test
    fun `switch on and course not ended is active, an ended course or the switch off is not`() {
        assertTrue(row(courseStatus = "CURRENT").countsAsActive)
        assertTrue("an upcoming course stays active", row(courseStatus = "UPCOMING").countsAsActive)
        assertTrue("a server without courseStatus keeps the switch", row(courseStatus = null).countsAsActive)
        assertTrue("an unknown word changes nothing", row(courseStatus = "SOMETHING_NEW").countsAsActive)
        assertFalse(row(courseStatus = "ENDED").countsAsActive)
        assertFalse(row(active = false, courseStatus = "CURRENT").countsAsActive)
        assertTrue("the switch itself is untouched", row(courseStatus = "ENDED").active)
    }

    @Test
    fun `the archived section opens an ended course instead of offering a restore that changes nothing`() {
        assertTrue(ArchivedMedicationsSection.endedCourseOnly(row(courseStatus = "ENDED")))
        assertTrue(ArchivedMedicationsSection.endedCourseOnly(row(active = false, courseStatus = "ENDED")))
        assertFalse(ArchivedMedicationsSection.endedCourseOnly(row(active = false, courseStatus = "CURRENT")))
    }

    @Test
    fun `the row reads Ended and the window status says nothing for an ended course`() {
        val ended = row(courseStatus = "ENDED")
        assertEquals(ActiveMedicationDisplayState.beendet, ActiveMedicationDisplayState.from(ended))
        assertNull(MedicationWindowStatus.reduce(ended))
        assertEquals(ActiveMedicationDisplayState.aktiv, ActiveMedicationDisplayState.from(row(courseStatus = "CURRENT")))
    }

    private fun pastCourse(singleDose: Boolean): Medication = decoded(
        """{"id":"${if (singleDose) "once" else "daily"}","name":"Amoxicillin","dose":"500 mg","active":${!singleDose},"oneShot":$singleDose,
            "startsOn":"2026-11-02","endsOn":"2026-11-02","courseStatus":"ENDED","pausedAt":${if (singleDose) "\"2026-11-03T08:00:00.000Z\"" else "null"},
            "schedules":[{"windowStart":"08:00","timesOfDay":["08:00"],"scheduleType":"SCHEDULED"}]}""",
    )

    @Test
    fun `a single dose and a daily course with the same past dates read the same`() {
        val once = pastCourse(singleDose = true)
        val daily = pastCourse(singleDose = false)
        assertTrue("the two switches are apart", !once.active && daily.active)
        for (medication in listOf(once, daily)) {
            assertEquals(ActiveMedicationDisplayState.beendet, ActiveMedicationDisplayState.from(medication))
            assertTrue(ArchivedMedicationsSection.endedCourseOnly(medication))
            val offered = MedicationLifecycleAction.offered(medication)
            assertTrue("$offered", MedicationLifecycleAction.pause !in offered && MedicationLifecycleAction.reactivate !in offered)
        }
    }

    @Test
    fun `only a course that has not ended reads Paused with the switch off and offers resume`() {
        val paused = row(active = false, courseStatus = "CURRENT")
        assertEquals(ActiveMedicationDisplayState.pausiert, ActiveMedicationDisplayState.from(paused))
        assertEquals(listOf(MedicationLifecycleAction.reactivate), MedicationLifecycleAction.offered(paused))
        assertTrue(MedicationLifecycleAction.pause in MedicationLifecycleAction.offered(row(courseStatus = "CURRENT")))
        assertEquals(ActiveMedicationDisplayState.pausiert, ActiveMedicationDisplayState.from(row(active = false, courseStatus = "UPCOMING")))
    }
}

class MedicationAppleHealthScheduleHintTests {
    private fun medication(extra: String = "", schedules: String = "[]"): Medication =
        decoded("""{"id":"med-1","name":"Ramipril","dose":"5 mg","active":true,"schedules":$schedules$extra}""")

    @Test
    fun `a mirrored medication without a plan needs one, and only that`() {
        val mirrored = ""","externalSource":"APPLE_HEALTH""""
        assertTrue(medication(mirrored).needsScheduleFromAppleHealth)
        assertFalse("entered here", medication().needsScheduleFromAppleHealth)
        assertFalse("taken as needed", medication("""$mirrored,"asNeeded":true""").needsScheduleFromAppleHealth)
        assertFalse("a single dose", medication("""$mirrored,"oneShot":true""").needsScheduleFromAppleHealth)
        assertFalse("kept as a record", medication("""$mirrored,"trackIntake":false""").needsScheduleFromAppleHealth)
        val planned = medication(mirrored, """[{"windowStart":"08:00","timesOfDay":["08:00"],"scheduleType":"SCHEDULED"}]""")
        assertFalse("it has a plan", planned.needsScheduleFromAppleHealth)
    }
}

class MedicationChangeDoseTests {
    @Test
    fun `the row shows to whoever may change the medication and leads somewhere`() {
        val open = {}
        assertTrue("unknown reads as the own record", MedicationChangeDose.isOffered(access = null))
        assertTrue(MedicationChangeDose.isOffered(AccountAccess.ownerOnly))
        assertNotNull(MedicationChangeDose.action(AccountAccess.ownerOnly, open))
        assertNull("without a way there is no row", MedicationChangeDose.action(AccountAccess.ownerOnly, open = null))
    }
}
