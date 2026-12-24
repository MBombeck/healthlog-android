package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SymptomUsageTests.swift`: the symptoms by use, and the intensity a pick begins on. */
class SymptomUsageTests {
    private fun definition(id: String, count: Int?, last: String? = null) =
        SymptomDefinition(id = id, label = id, recent = count?.let { SymptomRecentUse(count30d = it, lastOccurredAt = last) })

    private fun event(id: String, definitionId: String, intensity: Int) =
        SymptomEvent(id = id, definitionId = definitionId, occurredAt = "2026-11-20T08:00:00Z", intensity = intensity, note = null, episodeId = null)

    @Test
    fun `most used in thirty days first, the later one ahead on a tie, unused in the order of the server`() {
        val list = listOf(
            definition("unusedA", 0), definition("twiceOld", 2, "2026-11-01T08:00:00Z"), definition("noSummary", null), definition("five", 5, "2026-10-30T08:00:00Z"),
            definition("twiceNew", 2, "2026-11-19T08:00:00Z"), definition("unusedB", 0, "2026-08-01T08:00:00Z"),
        )
        assertEquals(listOf("five", "twiceNew", "twiceOld", "unusedA", "noSummary", "unusedB"), SymptomUsage.orderedByUse(list).map { it.id })
    }

    @Test
    fun `an older server keeps its order`() =
        assertEquals(listOf("c", "a", "b"), SymptomUsage.orderedByUse(listOf("c", "a", "b").map { definition(it, null) }).map { it.id })

    @Test
    fun `the last intensity is that of the newest`() {
        val events = listOf(event("e3", "cough", 6), event("e2", "cough", 2), event("e1", "headache", 4))
        assertEquals(mapOf("cough" to 6, "headache" to 4), SymptomUsage.latestIntensities(events))
    }

    @Test
    fun `a pick begins on its last intensity, and what the person sets stays`() {
        val two = SymptomPicks().toggle("cough", last = 6).toggle("headache", last = 4)
        assertTrue(two.holdsPreset)
        assertEquals(listOf("cough", "headache"), two.picked)
        assertEquals(mapOf("cough" to 6, "headache" to 4), two.intensities)
        val open = two.toggle("nausea", last = null)
        assertNull(open.intensities["nausea"])
        assertFalse("one without an intensity cannot be sent", open.isComplete)
        val set = open.setIntensity("cough", 3).setIntensity("headache", 5).setIntensity("nausea", 2)
        assertFalse("they are the person's own now", set.holdsPreset)
        assertTrue(set.isComplete)
        val without = set.toggle("cough", last = 6)
        assertEquals(listOf("headache", "nausea"), without.picked)
        val again = without.toggle("cough", last = 6)
        assertEquals(3, again.intensities["cough"])
        assertEquals(listOf("headache", "nausea", "cough"), again.picked)
    }

    @Test
    fun `an intensity chosen before the symptom goes to the first one`() {
        assertFalse(SymptomPicks().isComplete)
        val first = SymptomPicks(draft = 7).toggle("cough", last = 2)
        assertEquals(7, first.intensities["cough"])
        assertFalse(first.holdsPreset)
        assertNull(first.toggle("headache", last = null).intensities["headache"])
    }

    @Test
    fun `after a save that stopped half way only the rest stays`() {
        val rest = SymptomPicks(picked = listOf("a", "b", "c"), intensities = mapOf("a" to 1, "b" to 2, "c" to 3)).keepOnly(listOf("c", "b"))
        assertEquals(listOf("b", "c"), rest.picked)
        assertTrue(rest.isComplete)
    }

    @Test
    fun `an odd or missing use costs the use and not the symptom`() {
        val list = hlJson.decodeFromString(
            SymptomDefinitionList.serializer(),
            """
            {"definitions":[
              {"id":"a","label":"Husten","sortOrder":0,"isActive":true,"recent":{"count30d":3,"maxIntensity30d":7,"lastOccurredAt":"2026-11-19T08:00:00.000Z"}},
              {"id":"b","label":"Kopfweh","sortOrder":1,"isActive":true,"recent":"odd"},
              {"id":"c","label":"Übelkeit","sortOrder":2,"isActive":true}
            ],"limit":30}
            """,
        )
        assertEquals(listOf(3, null, null), list.definitions.map { it.recent?.count30d })
        assertNotNull(list.definitions[0].recent?.lastOccurredDate)
    }
}
