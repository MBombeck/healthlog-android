package dev.healthlog.android.models

import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The nutrients on the wire and the catalogue of what a health store can have. That each has a name is in NutrientDetailSeriesTests, which has the texts. */
class NutrientBatchDTOTests {
    private fun item(code: NutrientCode) = NutrientCatalog.all.first { it.code == code }

    private fun wire(entry: NutrientIntakeEntryDTO): JsonObject = Json.parseToJsonElement(encodeJSON(entry).decodeToString()).jsonObject

    @Test
    fun `the catalogue has every code that may be sent, once and in a unit of the server`() {
        assertEquals(26, NutrientCatalog.all.size)
        assertEquals(46, NutrientCode.serverCases.size)
        assertEquals(47, NutrientCode.entries.size)
        val codes = NutrientCatalog.syncItems(includingMacros = true).map { it.code }
        assertEquals(codes.size, codes.toSet().size)
        assertEquals(NutrientCode.serverCases.filter { it.isSyncable }.toSet(), codes.toSet())
        for (code in listOf(NutrientCode.dha, NutrientCode.epa, NutrientCode.chloride, NutrientCode.alcohol, NutrientCode.unknown)) assertFalse(code.rawValue, code in codes)
        for (item in NutrientCatalog.all) {
            assertTrue(item.code.rawValue, item.unit in setOf("mg", "ug", "ml"))
            assertTrue(item.code.rawValue, item.hkIdentifier.startsWith("HKQuantityTypeIdentifierDietary"))
        }
    }

    @Test
    fun `names and units are those of the server`() {
        assertEquals("HKQuantityTypeIdentifierDietaryVitaminA" to "ug", item(NutrientCode.vitaminA).let { it.hkIdentifier to it.unit })
        assertEquals("mg", item(NutrientCode.vitaminC).unit)
        assertEquals("HKQuantityTypeIdentifierDietaryVitaminB12" to "ug", item(NutrientCode.vitaminB12).let { it.hkIdentifier to it.unit })
        assertEquals("HKQuantityTypeIdentifierDietaryWater" to "ml", item(NutrientCode.water).let { it.hkIdentifier to it.unit })
        assertEquals("HKQuantityTypeIdentifierDietaryCaffeine" to "mg", item(NutrientCode.caffeine).let { it.hkIdentifier to it.unit })
        assertEquals("HKQuantityTypeIdentifierDietaryPantothenicAcid", item(NutrientCode.pantothenicAcid).hkIdentifier)
    }

    @Test
    fun `energy and what it comes from stand apart from the vitamins and minerals`() {
        val macros = NutrientCatalog.macros.map { it.code.rawValue }
        for (code in listOf("energy", "carbohydrates", "protein", "fat", "sugar", "fiber", "sodium", "potassium")) assertTrue(code, code in macros)
        for (banned in listOf("Sodium", "Potassium", "Carbohydrates", "Protein", "Sugar", "Fiber", "FatTotal", "EnergyConsumed")) {
            assertTrue(banned, NutrientCatalog.all.none { banned in it.hkIdentifier })
        }
    }

    @Test
    fun `what only Health Connect or a token brings is read as a word and never goes out`() {
        val wire = listOf("alcohol", "chloride", "folic_acid", "trans_fat", "unsaturated_fat", "energy_from_fat")
        for (raw in wire) {
            val code = NutrientCode.tolerant(raw)
            assertEquals(raw, code.rawValue)
            assertFalse(raw, code.isSyncable)
            assertFalse(raw, NutrientDisplay.missingReferenceMeansNoSex(code))
        }
        val request = NutrientBatchRequestDTO.of(wire.map { NutrientIntakeEntryDTO(day = "2027-01-02", nutrient = NutrientCode.tolerant(it), unit = "mg", amount = 1.0) })
        assertTrue(request.entries.isEmpty())
    }

    @Test
    fun `the codes are written as the server writes them`() {
        val written = mapOf(
            NutrientCode.vitaminA to "vitamin_a", NutrientCode.pantothenicAcid to "pantothenic_acid", NutrientCode.vitaminB6 to "vitamin_b6",
            NutrientCode.vitaminB12 to "vitamin_b12", NutrientCode.thiamin to "thiamin", NutrientCode.iodine to "iodine",
        )
        for ((code, raw) in written) assertEquals(raw, code.rawValue)
    }

    @Test
    fun `an entry has day, nutrient, unit and amount, and its version only when there is one`() {
        val plain = wire(NutrientIntakeEntryDTO(day = "2026-07-07", nutrient = NutrientCode.vitaminC, unit = "mg", amount = 90.0))
        assertEquals("""{"day":"2026-07-07","nutrient":"vitamin_c","unit":"mg","amount":90.0}""", plain.toString())
        val versioned = wire(NutrientIntakeEntryDTO(day = "2026-07-07", nutrient = NutrientCode.water, unit = "ml", amount = 2000.0, externalSourceVersion = "phone-1"))
        assertEquals("\"phone-1\"", versioned["externalSourceVersion"].toString())
    }

    @Test
    fun `the answer says what became of each entry`() {
        val response = decodeJSON<NutrientBatchResponseDTO>(
            """{"processed":3,"inserted":1,"updated":1,"skipped":[{"index":2,"reason":"unit_mismatch"}],
                "entries":[{"index":0,"status":"inserted"},{"index":1,"status":"updated"},{"index":2,"status":"skipped","reason":"unit_mismatch"}]}""".encodeToByteArray(),
        )
        assertEquals(listOf(3, 1, 1), listOf(response.processed, response.inserted, response.updated))
        assertEquals("unit_mismatch", response.skipped.first().reason)
        assertEquals(listOf(NutrientEntryStatus.inserted, NutrientEntryStatus.updated, NutrientEntryStatus.skipped), response.entries.map { it.status })
    }
}
