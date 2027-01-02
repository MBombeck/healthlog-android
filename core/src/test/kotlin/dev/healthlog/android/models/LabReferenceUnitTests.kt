package dev.healthlog.android.models

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.screens.labs.LabPrintedUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which readings of a marker may stand side by side. */
class LabReferenceUnitTests {
    private fun row(unit: String, value: Double? = 1.0) = LabResultDTO(
        id = unit, biomarkerId = "m", panel = null, analyte = "LDL", value = value, unit = unit, referenceLow = null, referenceHigh = null, takenAt = "",
        source = "MANUAL", hasNote = false, rangeStatus = LabRangeStatus.unknown, createdAt = "", updatedAt = "",
    )

    private fun marker(unit: String) = BiomarkerDTO(
        id = "m", name = "LDL", unit = unit, lowerBound = null, upperBound = null, panel = null, hasContext = false, context = null, createdAt = "", updatedAt = "",
    )

    private fun of(marker: BiomarkerDTO?, vararg units: String) = LabReferenceUnit.of(marker, units.map { row(it) }).unit

    @Test
    fun `the marker says the unit, and without one the newest reading that has one`() {
        assertEquals("mmol/L", of(marker("mmol/L"), "mg/dL"))
        assertEquals("without a unit is a statement too", "1", of(marker("1"), "mg/dL"))
        assertEquals("mg/dL", of(marker(" "), "", "mg/dL", "g/L"))
        assertEquals("mg/dL", of(null, "", "mg/dL"))
        assertEquals("", of(null, "", ""))
    }

    @Test
    fun `only readings in that unit are compared, however it is spelled`() {
        val reference = LabReferenceUnit("mg/dL")
        assertEquals(listOf("mg/dL", "mg / dl"), reference.comparable(listOf("", "mg/dL", "mmol/L", "1", "mg / dl").map { row(it) }).map { it.unit })
        assertFalse("giga is not gram", LabReferenceUnit("G/L").covers(row("g/L")))
        assertTrue("words are on no scale", reference.covers(row("", value = null)))
        for (none in listOf("", "1")) assertEquals(2, LabReferenceUnit(none).comparable(listOf("", "1", "mg/dL").map { row(it) }).size)
    }

    @Test
    fun `a unit is missing only where the marker has one and the number says nothing`() {
        assertTrue(LabReferenceUnit("mg/dL").isMissing(row(" ")))
        for (unit in listOf("mg/dL", "mmol/L", "1")) assertFalse(unit, LabReferenceUnit("mg/dL").isMissing(row(unit)))
        assertFalse(LabReferenceUnit("mg/dL").isMissing(row("", value = null)))
        for (none in listOf("", "1")) assertFalse(LabReferenceUnit(none).isMissing(row("")))
        val words = row("", value = null).copy(valueText = "<5", unitMissing = true)
        assertTrue("the word of the server comes first", LabReferenceUnit("mg/dL").isMissing(words))
        assertFalse(LabReferenceUnit("").covers(row("").copy(unitMissing = true)))
        assertFalse(LabReferenceUnit("mg/dL").isMissing(row("").copy(unitMissing = false)))
    }

    @Test
    fun `a number goes out with the unit the form showed`() {
        assertEquals("mg/dL", LabPrintedUnit.stated("", markerUnit = "mg/dL"))
        assertEquals("mmol/L", LabPrintedUnit.stated(" mmol/L ", markerUnit = "mg/dL"))
        for (none in listOf("", "1", null)) assertNull(LabPrintedUnit.stated("", markerUnit = none))
    }
}
