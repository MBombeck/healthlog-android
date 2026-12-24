package dev.healthlog.android.models

import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PractitionersTests {
    private fun json(write: PractitionerWrite): JsonObject = hlJson.parseToJsonElement(encodeJSON(write).decodeToString()).jsonObject
    private val entry = PractitionerEntry("p1", "Dr. Weber", "Dermatologie", "Hautpraxis am Markt", "Markt 1", "0234 1")

    @Test
    fun `a new entry names only what is filled`() {
        assertNull(PractitionerDraft().createBody())
        val body = json(checkNotNull(PractitionerDraft(name = " Dr. Weber ", phone = "0234 1").createBody()))
        assertEquals(setOf("name", "phone"), body.keys)
        assertEquals("Dr. Weber", body.getValue("name").jsonPrimitive.content)
    }

    @Test
    fun `a practice alone becomes the name and is not said twice`() {
        val draft = PractitionerDraft(practice = "Praxis Nord")
        assertTrue(draft.canSave)
        val body = json(checkNotNull(draft.createBody()))
        assertEquals(setOf("name"), body.keys)
        assertEquals("Praxis Nord", body.getValue("name").jsonPrimitive.content)
    }

    @Test
    fun `an edit sends what changed and clears with null`() {
        val original = PractitionerDraft.of(entry)
        assertTrue(original.patch(from = original).isEmpty)
        val body = json(original.copy(specialty = "", note = "Parken im Hof").patch(from = original))
        assertEquals(setOf("specialty", "note"), body.keys)
        assertEquals(JsonNull, body["specialty"])
    }

    @Test
    fun `a known practice fills only the empty fields`() {
        val known = listOf(PractitionerSuggestions.Practice("Praxis Nord", location = "Nordstr. 1", phone = "0234 9"))
        val draft = PractitionerDraft(phone = "0234 5").settingPractice("praxis nord", known = known)
        assertEquals(listOf("praxis nord", "Nordstr. 1", "0234 5"), listOf(draft.practice, draft.location, draft.phone))
        assertEquals("Nordstr. 1", draft.settingPractice("Praxis Nord Ost", known = known).location)
    }

    @Test
    fun `a deleted entry leaves a new choice and stays on the record that already names it`() {
        assertNull(PractitionerEntry.choice("p1", afterDeleting = "p1", original = null))
        assertNull(PractitionerEntry.choice("p1", afterDeleting = "p1", original = "p2"))
        assertEquals("p1", PractitionerEntry.choice("p1", afterDeleting = "p1", original = "p1"))
        assertEquals("p2", PractitionerEntry.choice("p2", afterDeleting = "p1", original = "p1"))
        assertNull(PractitionerEntry.choice(null, afterDeleting = "p1", original = "p1"))
    }

    @Test
    fun `a page with an unreadable entry still says how many rows it had`() {
        val page = hlJson.decodeFromString<PractitionerEntryPage>("""[{"id":"b","name":"Zahn"},{"name":"ohne Id"},{"id":"a","name":"Auge","phone":null}]""")
        assertEquals(listOf("b", "a"), page.entries.map { it.id })
        assertEquals("the next page starts behind every row", 3, page.rowCount)
    }
}
