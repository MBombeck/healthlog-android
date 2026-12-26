package dev.healthlog.android.screens.aboutme

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who finds the places of an injection under "About me". That the row is there: `AboutMeCapture`. */
class InjectionSitesPlacementTests {
    private fun medication(form: String? = null, treatment: String? = null) =
        Medication(id = "$form$treatment", name = "Medication", dose = "5 mg", schedule = MedicationSchedule(entries = emptyList()), deliveryForm = form, treatmentClass = treatment)

    @Test
    fun `the row needs a medication that is injected`() {
        val oral = medication("ORAL")
        assertFalse(AboutMeScreen.showsInjectionSites(emptyList()))
        assertFalse(AboutMeScreen.showsInjectionSites(listOf(oral)))
        assertTrue(AboutMeScreen.showsInjectionSites(listOf(oral, medication("INJECTION"))))
        assertTrue(AboutMeScreen.showsInjectionSites(listOf(medication(treatment = "GLP1"))))
    }
}
