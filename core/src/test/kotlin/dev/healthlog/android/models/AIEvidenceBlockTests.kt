package dev.healthlog.android.models

import org.junit.Assert.assertEquals
import org.junit.Test

/** The evidence block of the coach never reaches a text the app shows. */
class AIEvidenceBlockTests {
    private val briefing = "Dzień dobry\nKrótki akapit z podsumowaniem dnia.\n\n---KEYVALUES---\nKroki: 4200 [kroków/dzień] (ostatnie 7 dni)\n---END---\n"
    private val clean = "Dzień dobry\nKrótki akapit z podsumowaniem dnia."

    @Test
    fun `a briefing loses the block and keeps its paragraph`() = assertEquals(clean, AIEvidenceBlock.stripped(briefing))

    @Test
    fun `text without a marker comes back unchanged, whitespace and all`() {
        val text = "  Ein ganz normaler Absatz.\n\nMit zwei Teilen.  "
        assertEquals(text, AIEvidenceBlock.stripped(text))
    }

    @Test
    fun `a block without its closing marker runs to the end`() =
        assertEquals("Prose first.", AIEvidenceBlock.stripped("Prose first.\n---KEYVALUES---\nSteps: 4200 [steps/day] (last 7 days)"))

    @Test
    fun `prose after the block stays, and a stray closing marker goes`() {
        assertEquals("Before.\n\nAfter.", AIEvidenceBlock.stripped("Before.\n\n---KEYVALUES---\nA: 1 [x] (y)\n---END---\n\nAfter."))
        assertEquals("Done.", AIEvidenceBlock.stripped("Done.\n---END---"))
    }

    @Test
    fun `a text that is only the block reads as empty`() =
        assertEquals("", AIEvidenceBlock.stripped("---KEYVALUES---\nA: 1 [x] (y)\n---END---"))
}
