package dev.healthlog.android.pharmacokinetics

import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.DrugID
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.InjectionFrequency
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The labels as the server and iOS have them. A number that changes here changes a curve. */
class GLP1DrugCatalogTests {
    @Test
    fun `five of them, each with its brands and constants that can be calculated with`() {
        assertEquals(listOf(DrugID.tirzepatide, DrugID.semaglutide, DrugID.liraglutide, DrugID.dulaglutide, DrugID.exenatide), GLP1DrugCatalog.allDrugIDs)
        for (id in GLP1DrugCatalog.allDrugIDs) {
            val record = GLP1DrugCatalog.drug(`for` = id)
            assertTrue("$id", record.brands.isNotEmpty() && record.inn.isNotEmpty())
            val constants = with(record.pharmacology) {
                listOfNotNull(halfLifeDays, tmaxHours, bioavailability, vdLitersPerKg, clearanceLPerHour70kg, absorptionRateHourlyKa)
            }
            assertTrue("$id $constants", constants.all { it > 0 } && record.pharmacology.bioavailability <= 1)
            assertTrue("$id ${record.sourceEMA}", record.sourceEMA.startsWith("https://www.ema.europa.eu/"))
        }
    }

    @Test
    fun tirzepatide() {
        val record = GLP1DrugCatalog.drug(`for` = DrugID.tirzepatide)
        assertEquals("Tirzepatide", record.inn)
        assertEquals(listOf("Mounjaro", "Zepbound"), record.brands)
        assertEquals(GLP1DrugCatalog.DrugClass.gipGlp1DualAgonist, record.drugClass)
        assertEquals(InjectionFrequency.weekly, record.standardInjectionFrequency)
        assertEquals(15.0, record.maxDoseMg, 0.0)
        assertEquals(listOf(2.5, 5.0, 7.5, 10.0, 12.5, 15.0), record.titrationStepsMg)
        assertEquals(5.0, record.pharmacology.halfLifeDays, 0.0)
        assertEquals(24.0, record.pharmacology.tmaxHours, 0.0)
        assertEquals(0.0373, record.pharmacology.absorptionRateHourlyKa)
        assertEquals(0.8, record.pharmacology.bioavailability, 0.0)
        assertEquals(GLP1DrugCatalog.CompartmentModel.twoCompartment, record.pharmacology.compartmentModel)
        assertEquals("10.1002/psp4.13099", record.sourceJournal?.doi)
    }

    @Test
    fun `semaglutide, one brand of which is swallowed`() {
        val record = GLP1DrugCatalog.drug(`for` = DrugID.semaglutide)
        assertEquals(listOf("Ozempic", "Wegovy", "Rybelsus"), record.brands)
        assertEquals(Route.subcutaneous, record.route)
        assertEquals(Route.oral, GLP1DrugCatalog.route(`for` = DrugID.semaglutide, brand = "Rybelsus"))
        assertEquals(Route.subcutaneous, GLP1DrugCatalog.route(`for` = DrugID.semaglutide, brand = "Ozempic"))
        assertEquals(Route.subcutaneous, GLP1DrugCatalog.route(`for` = DrugID.semaglutide, brand = "Wegovy"))
        assertEquals(Route.subcutaneous, GLP1DrugCatalog.route(`for` = DrugID.tirzepatide, brand = "Mounjaro"))
        assertNull(GLP1DrugCatalog.route(`for` = DrugID.liraglutide, brand = "Mounjaro"))
    }

    @Test
    fun `the three others`() {
        val liraglutide = GLP1DrugCatalog.drug(`for` = DrugID.liraglutide)
        assertEquals(InjectionFrequency.daily, liraglutide.standardInjectionFrequency)
        assertEquals(13.0 / 24.0, liraglutide.pharmacology.halfLifeDays, 1e-12)
        assertEquals(11.0, liraglutide.pharmacology.tmaxHours, 0.0)
        assertEquals(listOf("Saxenda", "Victoza"), liraglutide.brands)
        val exenatide = GLP1DrugCatalog.drug(`for` = DrugID.exenatide)
        assertEquals(InjectionFrequency.twiceDaily, exenatide.standardInjectionFrequency)
        assertEquals(2.4 / 24.0, exenatide.pharmacology.halfLifeDays, 1e-12)
        assertEquals(listOf("Byetta", "Bydureon"), exenatide.brands)
        val dulaglutide = GLP1DrugCatalog.drug(`for` = DrugID.dulaglutide)
        assertEquals(InjectionFrequency.weekly, dulaglutide.standardInjectionFrequency)
        assertEquals(1, dulaglutide.dosesPerPen)
        assertEquals(listOf("Trulicity"), dulaglutide.brands)
    }

    @Test
    fun `found by the name of the brand, however it is written`() {
        val brands = mapOf(
            "Mounjaro" to DrugID.tirzepatide, "mounjaro" to DrugID.tirzepatide, "MOUNJARO" to DrugID.tirzepatide, "Zepbound" to DrugID.tirzepatide,
            "Ozempic" to DrugID.semaglutide, "Wegovy" to DrugID.semaglutide, "Rybelsus" to DrugID.semaglutide, "Saxenda" to DrugID.liraglutide,
            "Victoza" to DrugID.liraglutide, "Trulicity" to DrugID.dulaglutide, "Byetta" to DrugID.exenatide, "Bydureon" to DrugID.exenatide,
            "" to null, "   " to null, "Paracetamol" to null, "Retatrutide" to null,
        )
        for ((brand, expected) in brands) assertEquals(brand, expected, GLP1DrugCatalog.findDrugID(byBrand = brand))
    }

    @Test
    fun `found in the name a person gave the medication`() {
        val names = mapOf(
            "Mounjaro 7.5 mg" to DrugID.tirzepatide, "Ozempic 1mg weekly" to DrugID.semaglutide, "Saxenda 3 mg daily" to DrugID.liraglutide,
            "TRULICITY" to DrugID.dulaglutide, "Paracetamol 500mg" to null, "Wegovy" to DrugID.semaglutide,
        )
        for ((name, expected) in names) assertEquals(name, expected, GLP1DrugCatalog.detectDrugID(fromMedicationName = name))
    }
}
