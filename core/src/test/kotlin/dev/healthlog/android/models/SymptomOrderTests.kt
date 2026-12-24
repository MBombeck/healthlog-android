package dev.healthlog.android.models

import dev.healthlog.android.util.encodeJSON
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `SymptomDefinitionsTests.swift`: changing and ordering the person's own symptoms. */
class SymptomOrderTests {
    private fun symptom(id: String, place: Int, icon: String? = null) = SymptomDefinition(id = id, label = id.uppercase(), icon = icon, sortOrder = place)

    @Test
    fun `an edit sends only what changed, and the sign that stands in for none is no edit`() {
        val stored = symptom("a", 0)
        assertTrue(SymptomDefinitionPatch.between(stored, label = "A", icon = SymptomIcon.fallback).isEmpty)
        assertEquals("""{"label":"Aura","icon":"Zap"}""", encodeJSON(SymptomDefinitionPatch.between(stored, label = "Aura", icon = "Zap")).decodeToString())
        assertEquals("""{"isActive":false}""", encodeJSON(SymptomDefinitionPatch(isActive = false)).decodeToString())
    }

    @Test
    fun `a move swaps two neighbours and writes nothing else`() {
        val list = listOf(symptom("a", 0), symptom("b", 3), symptom("c", 7))
        assertEquals(listOf(SymptomOrder.Change("b", 7), SymptomOrder.Change("c", 3)), SymptomOrder.changes(list, moving = "b", by = 1))
        for ((id, by) in listOf("a" to -1, "c" to 1, "x" to 1)) assertTrue(id, SymptomOrder.changes(list, moving = id, by = by).isEmpty())
        val same = listOf("a", "b", "c").map { symptom(it, 0) }
        assertEquals("on one place they are numbered anew", listOf(SymptomOrder.Change("c", 1), SymptomOrder.Change("b", 2)), SymptomOrder.changes(same, moving = "c", by = -1))
    }

    @Test
    fun `every sign of the server has a symbol of its own`() {
        assertEquals(20, SymptomIcon.allowList.size)
        assertEquals(listOf("Tag"), SymptomIcon.allowList.filter { SymptomIcon.systemImage(it) == "tag" })
    }
}
