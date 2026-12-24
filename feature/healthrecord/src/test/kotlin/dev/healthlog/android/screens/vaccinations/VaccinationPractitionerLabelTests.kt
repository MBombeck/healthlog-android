package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.models.Vaccination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `VaccinationPractitionerLabelTests.swift`: the doctor first, the practice under the name. */
class VaccinationPractitionerLabelTests {
    private val practice = "Hausarztpraxis Lindenstraße"

    @Test
    fun `two doctors of one practice read apart`() {
        for (name in listOf("Dr. Brandt", "Dr. Yilmaz")) assertEquals(name to practice, VaccinationsPresentation.practitionerLines(name, practice))
    }

    @Test
    fun `without a name the practice stands alone`() {
        for (name in listOf(null, "", "  ")) assertEquals(practice to null, VaccinationsPresentation.practitionerLines(name, practice))
    }

    @Test
    fun `a name without a practice, or the same words twice, is one line`() {
        assertEquals("Dr. Brandt" to null, VaccinationsPresentation.practitionerLines("Dr. Brandt", null))
        assertEquals("Praxis Nord" to null, VaccinationsPresentation.practitionerLines("Praxis Nord", " Praxis Nord "))
    }

    @Test
    fun `neither a name nor a practice is no line`() = assertNull(VaccinationsPresentation.practitionerLines(null, " "))

    @Test
    fun `the doctor of a dose is called by the name first`() {
        assertEquals("Dr. Brandt", Vaccination.Practitioner(id = "p1", name = "Dr. Brandt", practice = practice).displayName)
        assertEquals(practice, Vaccination.Practitioner(id = "p2", name = null, practice = practice).displayName)
    }
}
