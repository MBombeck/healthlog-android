package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The minimum stock and the dose nobody weighs, as server 1.51 sends them. */
class MedicationSupplyFieldsTest {
    private fun medication(dose: String = "10 mg", fields: String = "") =
        hlJson.decodeFromString(MedicationWireDTO.serializer(), """{"id":"m","name":"M","dose":"$dose"$fields}""").toDomain()

    @Test
    fun `the minimum and the word of the server about it are read`() {
        val short = medication(fields = ""","minimumStockDoses":10,"belowMinimumStock":true,"stockDosesRemaining":10""")
        assertEquals(10, short.minimumStockDoses)
        assertEquals("not worked out here, whatever the numbers say", true, short.belowMinimumStock)
        assertNull(medication().minimumStockDoses)
        assertNull("an older server says nothing", medication().belowMinimumStock)
    }

    @Test
    fun `only a dose in applications is unmeasured`() {
        for (dose in listOf("1 applications", "0,5 applications", "applications", " 2 Applications ")) assertTrue(dose, medication(dose).isUnmeasured)
        for (dose in listOf("1 tablets", "10 mg", "", "2 applications a day", "applications of 5 ml")) assertFalse(dose, medication(dose).isUnmeasured)
    }

    @Test
    fun `its raw word is never shown`() {
        assertFalse("applications" == MedicationDoseText.shown("1 applications").substringAfter('\u00A0'))
        assertEquals("medications.dose.unit.applications.one", MedicationDoseText.shown("1 applications").substringAfter('\u00A0'))
    }
}
