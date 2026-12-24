package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.util.localized
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The further units of a marker on their way to the server: always the whole set, and nothing beside it. */
class LabMarkerUnitsStoreTests : StoreTest() {
    private val milli = BiomarkerUnitFactor(unit = "mil/mm3", factor = 1000.0)
    private val store by lazy { LabsStore(LabsRepository(world.api, world.outbox)) }

    private fun marker(units: String) =
        """{"id":"bm_wbc","name":"Leukocytes","unit":"10^3/µL","hasContext":false,"createdAt":"","updatedAt":"","aliases":[],"units":[$units]}"""

    private fun serve(units: String) {
        server.answer = { request ->
            when (request.url.encodedPath) {
                "/api/biomarkers" -> Answer.data("""{"biomarkers":[${marker("""{"unit":"mil/mm3","factor":1000}""")}]}""")
                "/api/biomarkers/bm_wbc" -> Answer.data(marker(units))
                "/api/labs/overview" -> Answer(404, """{"data":null,"error":"x"}""")
                else -> Answer.data("""{"results":[],"meta":{"total":0,"limit":500,"offset":0}}""")
            }
        }
    }

    private fun sentUnits(): String {
        val body = Json.parseToJsonElement(server.requests.single { it.method == "PUT" }.body?.utf8().orEmpty()).jsonObject
        assertEquals(setOf("units"), body.keys)
        return body.getValue("units").toString()
    }

    @Test
    fun `saving sends the whole set and nothing else`() = onMain {
        serve("""{"unit":"mil/mm3","factor":1000}""")
        assertTrue(store.setUnits(listOf(milli), `for` = "bm_wbc"))
        assertEquals("""[{"unit":"mil/mm3","factor":1000.0}]""", sentUnits())
        assertEquals(listOf(milli), store.biomarkers.single().units)
    }

    @Test
    fun `an edit goes onto the set the server holds right then`() = onMain {
        // Another device added /pL meanwhile.
        serve("""{"unit":"mil/mm3","factor":1000},{"unit":"/pL","factor":1000}""")
        val edited = listOf(milli, BiomarkerUnitFactor(unit = "G/L", factor = 1.0))
        assertTrue(store.setUnits(edited, editedFrom = listOf(milli), `for` = "bm_wbc"))
        assertEquals(listOf("GET", "PUT"), server.requests.filter { it.url.encodedPath == "/api/biomarkers/bm_wbc" }.map { it.method }.take(2))
        assertEquals("""[{"unit":"mil/mm3","factor":1000.0},{"unit":"/pL","factor":1000.0},{"unit":"G/L","factor":1.0}]""", sentUnits())
    }

    @Test
    fun `a refusal names the unit where the server does`() = onMain {
        val said = mapOf(
            """{"errorCode":"biomarkers.units.same_as_marker_unit","unit":"mg/dL"}""" to localized("labs.units.sameAsMarker %@", "mg/dL"),
            """{"errorCode":"biomarkers.units.duplicate","unit":"mg/dL"}""" to localized("labs.units.duplicate %@", "mg/dL"),
            """{"errorCode":"biomarkers.units.marker_unit_unset"}""" to localized("labs.units.markerUnitUnset"),
            """{"errorCode":"biomarkers.units.duplicate"}""" to localized("labs.units.duplicate.unnamed"),
        )
        for ((meta, sentence) in said) {
            server.answer = { Answer(422, """{"data":null,"error":"Invalid units","meta":$meta}""") }
            assertFalse(store.setUnits(listOf(BiomarkerUnitFactor(unit = "mg/dL", factor = 1.0)), `for` = "bm_wbc"))
            assertEquals(meta, sentence, store.lastError)
        }
    }
}
