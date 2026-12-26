package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Weight under the current GLP-1 dose. */
class Glp1PlateauTests {
    private fun answer(id: String = "") = hlJson.decodeFromString<Glp1Plateau.Answer>(
        """{"plateau":{"drug":"Alpha","doseValue":7.5,"doseUnit":"mg","doseSince":"2026-11-12","daysOnDose":41,"weightDeltaKg":-0.2,"readingsCount":8$id},"windowDays":21}""",
    )

    private fun medication(id: String, name: String, treatmentClass: String = "GLP1", active: Boolean = true) =
        Medication(id = id, name = name, dose = "7.5 mg", treatmentClass = treatmentClass, schedule = MedicationSchedule(emptyList<ScheduleEntry>()), active = active)

    @Test
    fun `the comparison is read, and null for none`() {
        val answer = answer()
        assertEquals(Triple(21, -0.2, "2026-11-12"), Triple(answer.windowDays, answer.plateau?.weightDeltaKg, answer.plateau?.doseSince))
        assertNull(hlJson.decodeFromString<Glp1Plateau.Answer>("""{"plateau":null,"windowDays":21}""").plateau)
    }

    @Test
    fun `it stands only on the page it is about, and on none when two could be meant`() {
        val plateau = checkNotNull(answer().plateau)
        val mine = medication("1", " Alpha Pen")
        val other = medication("2", "Beta")
        assertTrue(plateau.belongs(to = mine, among = listOf(mine, other)))
        assertFalse(plateau.belongs(to = other, among = listOf(mine, other)))
        assertFalse(plateau.belongs(to = mine, among = listOf(mine, medication("3", "Alpha_alt"))))
        assertTrue(plateau.belongs(to = mine, among = listOf(mine, medication("3", "Alpha alt", active = false))))
        assertFalse(plateau.belongs(to = medication("4", "Alpha", treatmentClass = "GENERIC"), among = emptyList()))
    }

    @Test
    fun `where the server names the medication, its id decides`() {
        val plateau = checkNotNull(answer(",\"medicationId\":\"2\"").plateau)
        assertTrue(plateau.belongs(to = medication("2", "Renamed"), among = emptyList()))
        assertFalse(plateau.belongs(to = medication("1", "Alpha"), among = emptyList()))
    }
}
