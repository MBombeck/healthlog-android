package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The logbook against a server that names its own entries. From `SideEffectTaxonomyTests.swift`. */
class SideEffectTaxonomyStoreTests : StoreTest() {
    private fun store() = SideEffectsLogbookStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)), MedicationTherapyLogRepository(world.api, world.outbox))

    private fun row(id: String, entry: String, label: String, more: String = "") =
        """{"id":"$id","userId":"u","medicationId":"med-1","category":"GENERAL","entry":"$entry","entryLabel":"$label","severity":2,"occurredAt":"${iso8601(HLClock.now())}","notes":null,"createdAt":null$more}"""

    @Test
    fun `an entry this app does not know keeps its name, goes out as it is and is never counted together`() = onMain {
        server.answer = {
            if (it.method == "GET") {
                Answer.data("""{"items":[${row("s1", "HAIR_LOSS", "Haarausfall")}],"meta":{"total":1},"taxonomy":{"groups":[{"key":"COMMON","label":null,"entries":[{"entry":"HAIR_LOSS","label":"Haarausfall","noteRequired":false}]}],"noteMaxLength":280}}""")
            } else {
                Answer.data(row("s2", "HAIR_LOSS", "Haarausfall"))
            }
        }
        val store = store()
        store.load()
        val read = store.entries.single()
        assertEquals("HAIR_LOSS" to "Haarausfall", read.serverEntry to read.entryLabel)
        assertTrue(store.summaryByKind.isEmpty())
        assertNull(store.log(loggedAt = HLClock.now(), entry = "HAIR_LOSS", severity = 2, note = null))
        assertTrue(""""entry":"HAIR_LOSS"""" in server.requests.last().body?.utf8().orEmpty())
        assertEquals(listOf("HAIR_LOSS", "HAIR_LOSS"), store.entries.map { it.serverEntry })
    }

    @Test
    fun `a note the server cannot read keeps its row and says so`() = onMain {
        server.answer = { Answer.data("""{"items":[${row("s1", "OTHER", "Other", ""","notesUnreadable":true""")}],"meta":{"total":1}}""") }
        val store = store()
        store.load()
        assertTrue(store.entries.single().noteUnreadable)
        assertNull(store.entries.single().note)
    }

    @Test
    fun `an entry that needs a note says so when the server refuses it, and is not kept`() = onMain {
        server.answer = { Answer.refusal(422, "medication.sideEffect.noteRequired") }
        val store = store()
        assertEquals("glp1.sideEffect.error.noteRequired", store.log(loggedAt = HLClock.now(), entry = "OTHER", severity = 2, note = null)?.userFacingDescription)
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `a note goes out no longer than the server takes, and never ends inside a character`() = onMain {
        server.answer = { Answer.data(row("s1", "OTHER", "Other")) }
        val store = store()
        store.log(loggedAt = HLClock.now(), entry = "OTHER", severity = 2, note = "x".repeat(400))
        assertEquals("x".repeat(280), store.entries.single().note)
        assertTrue(""""notes":"${"x".repeat(280)}"""" in server.requests.last().body?.utf8().orEmpty())
        // Four units each, and one more in front shifts them off the limit.
        store.log(loggedAt = HLClock.now().plusSeconds(60), entry = "OTHER", severity = 2, note = "x" + "\uD83C\uDDE9\uD83C\uDDEA".repeat(100))
        assertEquals("x" + "\uD83C\uDDE9\uD83C\uDDEA".repeat(69), store.entries.first().note)
    }
}
