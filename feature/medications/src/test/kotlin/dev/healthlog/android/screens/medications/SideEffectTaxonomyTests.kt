package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationSideEffectListDTO
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.SideEffectTaxonomy
import dev.healthlog.android.screens.glp1.SideEffectChoices
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.hlJson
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
}
