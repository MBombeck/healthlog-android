package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationMutationAck
import dev.healthlog.android.models.MedicationSideEffectCreate
import dev.healthlog.android.models.MedicationSideEffectDTO
import dev.healthlog.android.models.MedicationSideEffectListDTO
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.SideEffectTaxonomy
import dev.healthlog.android.screens.glp1.SideEffectChoices
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the picker of a side effect offers once the server sends its own list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SideEffectTaxonomyTests {
    @get:Rule
    val words = AppWords()

    private val key = ServerFeatureKey.sideEffectTaxonomy.rawValue

    private fun list(taxonomy: String) = hlJson.decodeFromString<MedicationSideEffectListDTO>("""{"items":[],"meta":{"total":0}$taxonomy}""")

    private val served: SideEffectTaxonomy = checkNotNull(
        list(
            ""","taxonomy":{"groups":[{"key":"COMMON","label":null,"entries":[{"entry":"NAUSEA","label":"Nausea","noteRequired":false},{"entry":"HAIR_LOSS","label":"Hair loss"},
            {"entry":"OTHER","label":"Other","noteRequired":true}]},{"key":"EMPTY","label":"Nothing","entries":[]}],"noteMaxLength":280}""",
        ).taxonomy,
    )

    @Test
    fun `a list without it, or with one this app cannot read, stays whole`() {
        for (extra in listOf("", ""","taxonomy":null""", ""","taxonomy":{"groups":"later"}""", ""","taxonomy":{"groups":[],"noteMaxLength":280}""")) {
            assertNull(extra, list(extra).taxonomy)
        }
    }

    @Test
    fun `with the key the picker is the server's list, without it nothing new is offered`() {
        val offered = SideEffectChoices.offered(served, builtIn = listOf(SideEffectKind.Category.cognitive), featureKeys = key)
        assertEquals("a group without entries is left out", listOf("COMMON"), offered.groups.map { it.key })
        assertEquals("an entry this app does not know is offered too", listOf("NAUSEA", "HAIR_LOSS", "OTHER"), offered.groups.flatMap { it.entries }.map { it.entry })
        assertEquals("NAUSEA", offered.first)
        for (older in listOf(
            SideEffectChoices.offered(served, builtIn = SideEffectKind.Category.entries, featureKeys = null),
            SideEffectChoices.offered(null, builtIn = SideEffectKind.Category.entries, featureKeys = key),
        )) {
            val entries = older.groups.flatMap { it.entries }.map { it.entry }
            assertEquals(21, entries.size)
            assertTrue("SKIN_REACTION" !in entries && "OTHER" !in entries)
        }
    }

    @Test
    fun `an entry that needs a note cannot be saved without one`() {
        val choices = SideEffectChoices(served)
        assertFalse(choices.canSave("OTHER", note = ""))
        assertTrue(choices.canSave("OTHER", note = "Dry mouth"))
        assertTrue(choices.canSave("NAUSEA", note = ""))
    }

    /** The answers and bodies the server's own contract gives as examples. */
    private inline fun <reified T> example(name: String, vararg path: String): T {
        val text = checkNotNull(javaClass.classLoader?.getResourceAsStream("contracts/v1.51.0/sideeffects/$name.json")).reader().readText()
        return hlJson.decodeFromJsonElement(path.fold(hlJson.parseToJsonElement(text)) { json, key -> json.jsonObject.getValue(key) })
    }

    private fun answered(name: String): MedicationSideEffectListDTO = example("get-side-effects$name.response", "body", "data")

    @Test
    fun `the list brings the entries to offer, and each row its name`() {
        val list = answered("")
        assertEquals(listOf("Other", "Nausea"), list.items.map { it.entryLabel })
        assertTrue(list.items.all { it.notesUnreadable == false })
        val taxonomy = checkNotNull(list.taxonomy)
        assertEquals(listOf(null), taxonomy.groups.map { it.label })
        assertEquals(
            listOf("NAUSEA", "VOMITING", "DIARRHEA", "CONSTIPATION", "ABDOMINAL_PAIN", "DIZZINESS", "LOW_ENERGY", "HEADACHE", "SKIN_REACTION", "OTHER"),
            taxonomy.entries.map { it.entry },
        )
        assertEquals(280, taxonomy.noteMaxLength)
    }

    @Test
    fun `an injection adds its site, and a GLP-1 medication gets the general entries last`() {
        val injection = checkNotNull(answered("-injection-de").taxonomy)
        assertEquals(listOf("COMMON" to null, "INJECTION_SITE" to "Injektionsstelle"), injection.groups.map { it.key to it.label })
        val glp1 = SideEffectChoices(checkNotNull(answered("-glp1").taxonomy))
        assertEquals(listOf("GI", "METABOLIC", "INJECTION_SITE", "COGNITIVE", "GLP1_SPECIFIC", "GENERAL"), glp1.groups.map { it.key })
        assertEquals(listOf("SKIN_REACTION", "OTHER"), glp1.groups.last().entries.map { it.entry })
        // Everything before them can be named by this app without the server.
        val known = SideEffectKind.entries.map { it.rawValue }
        assertEquals(emptyList<String>(), glp1.groups.dropLast(1).flatMap { it.entries }.map { it.entry }.filter { it !in known })
    }

    @Test
    fun `a new entry goes out with the server's own fields, and its answer and that of the deletion are read`() {
        val sent = example<MedicationSideEffectCreate>("post-side-effects.request", "body")
        assertEquals(MedicationSideEffectCreate("SKIN_REACTION", 3, Instant.parse("2026-12-23T19:15:00Z"), "Left forearm"), sent)
        assertEquals(setOf("entry", "notes", "occurredAt", "severity"), hlJson.encodeToJsonElement(sent).jsonObject.keys)
        val row = example<MedicationSideEffectDTO>("post-side-effects.response", "body", "data")
        assertEquals("cm4se003" to "Skin reaction", row.id to row.entryLabel)
        assertTrue(example<MedicationMutationAck>("delete-side-effects-logid.response", "body", "data").deleted)
    }
}
