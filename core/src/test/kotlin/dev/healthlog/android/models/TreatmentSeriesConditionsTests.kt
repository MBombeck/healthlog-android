package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A series treats several illnesses from server 1.51 on, and one on an older server. Never both keys in one body. */
class TreatmentSeriesConditionsTests {
    private fun decode(text: String): TreatmentSeriesDTO = decodeJSON(text.encodeToByteArray())

    private fun json(body: TreatmentSeriesWrite): JsonObject = hlJson.encodeToJsonElement(body).jsonObject

    private fun JsonObject.ids(): List<String>? = this["episodeIds"]?.jsonArray?.map { it.jsonPrimitive.content }

    private val draft = TreatmentSeriesDraft(title = "Physio", startsOn = Instant.parse("2026-11-02T00:00:00Z"))

    private val several = """
        {"id":"ser_1","title":"Physio","status":"ACTIVE",
         "conditions":[
           {"id":"ep_2","label":"Right hip","date":"2026-10-01","redacted":false},
           {"id":"ep_9","label":null,"date":null,"redacted":true},
           {"id":"ep_1","label":"Left knee","date":"2026-10-30","redacted":false}
         ],
         "condition":{"id":"ep_2","label":"Right hip","date":"2026-10-01","redacted":false}}
    """
    private val one = """{"id":"ser_1","title":"Physio","status":"ACTIVE","condition":{"id":"ep_1","label":"Left knee","date":"2026-10-30","redacted":false}}"""

    @Test
    fun `they are read in the order of the server`() {
        val series = decode(several)
        assertEquals(listOf("ep_2", "ep_9", "ep_1"), series.conditions.map { it.id })
        assertEquals("2026-10-01", series.conditions[0].date)
        assertTrue(series.conditions[1].redacted)
        assertEquals(listOf("Right hip", "Left knee"), series.conditions.mapNotNull { it.visibleLabel })
        assertEquals("ep_2", series.condition?.id)
    }

    @Test
    fun `the one of an older server is the only one`() {
        val series = decode(one)
        assertEquals(listOf(SeriesLinkedCondition(id = "ep_1", label = "Left knee", date = "2026-10-30")), series.conditions)
        assertEquals("ep_1", series.condition?.id)
    }

    @Test
    fun `one that cannot be read is left out alone`() {
        val series = decode("""{"id":"ser_1","status":"ACTIVE","conditions":[{"id":"ep_3","label":"Back","date":null,"redacted":false},{"label":"no id"}]}""")
        assertEquals(listOf("ep_3"), series.conditions.map { it.id })
        assertEquals("ep_3", series.condition?.id)
        assertTrue(decode("""{"id":"ser_1","status":"ACTIVE"}""").conditions.isEmpty())
        assertNull(decode("""{"id":"ser_1","status":"ACTIVE","conditions":[],"condition":null}""").condition)
    }

    @Test
    fun `a new series`() {
        val chosen = draft.togglingCondition("ep_2").togglingCondition("ep_1").copy(episodeId = "ep_stale")
        val whole = json(chosen.createBody(multipleConditions = true))
        assertEquals(listOf("ep_2", "ep_1"), whole.ids())
        assertFalse("episodeId" in whole)
        val none = json(draft.createBody(multipleConditions = true))
        assertFalse("episodeIds" in none || "episodeId" in none)
        val single = json(draft.copy(episodeId = "ep_1", episodeIds = listOf("ep_1", "ep_2")).createBody(multipleConditions = false))
        assertEquals("ep_1", single["episodeId"]?.jsonPrimitive?.content)
        assertFalse("episodeIds" in single)
    }

    @Test
    fun `a change that leaves them alone names none`() {
        val original = decode(several)
        val edited = TreatmentSeriesDraft.of(editing = original).copy(title = "Physio again")
        for (multiple in listOf(true, false)) {
            assertEquals(setOf("title"), json(edited.patch(against = original, multipleConditions = multiple)).keys)
        }
    }

    @Test
    fun `a changed set goes whole, the one nobody may see included`() {
        val original = decode(several)
        val edited = TreatmentSeriesDraft.of(editing = original).togglingCondition("ep_1").togglingCondition("ep_5")
        val body = json(edited.patch(against = original, multipleConditions = true))
        assertEquals(setOf("episodeIds"), body.keys)
        assertEquals(listOf("ep_2", "ep_9", "ep_5"), body.ids())
        val cleared = json(edited.copy(episodeIds = emptyList()).patch(against = original, multipleConditions = true))
        assertEquals(JsonArray(emptyList()), cleared["episodeIds"])
        assertFalse("episodeId" in cleared)
    }

    @Test
    fun `an older server is told null when it goes`() {
        val original = decode(one)
        val body = json(TreatmentSeriesDraft.of(editing = original).copy(episodeId = null).patch(against = original))
        assertEquals(mapOf("episodeId" to JsonNull), body.toMap())
    }

    @Test
    fun `read from an older server and changed on a newer one`() {
        val original = decode(one)
        val edited = TreatmentSeriesDraft.of(editing = original)
        assertEquals(listOf("ep_1"), edited.episodeIds)
        assertTrue(edited.patch(against = original, multipleConditions = true).isEmpty)
        assertEquals(listOf("ep_1", "ep_2"), json(edited.togglingCondition("ep_2").patch(against = original, multipleConditions = true)).ids())
    }

    @Test
    fun `a hundred at most`() {
        val full = (0 until 105).fold(draft) { held, index -> held.togglingCondition("ep_$index") }
        assertEquals(TreatmentSeriesDraft.conditionLimit, full.episodeIds.size)
        assertFalse("ep_0" in full.togglingCondition("ep_0").episodeIds)
    }

    @Test
    fun `an illness that is gone`() {
        fun refusal(status: Int, code: String) = TreatmentSeriesRefusal.isConditionNotFound(HLError.Server(status, code, "x"))
        assertTrue(refusal(404, "treatment_series.condition-not-found"))
        assertFalse(refusal(404, "treatment_series.practitioner-not-found"))
        assertFalse(refusal(422, "treatment_series.condition-not-found"))
        assertFalse(TreatmentSeriesRefusal.isConditionNotFound(HLError.Offline))
        assertTrue(TreatmentSeriesRefusal.isSeriesNotFound(HLError.Server(404, "encounter.series-not-found", "x")))
    }
}
