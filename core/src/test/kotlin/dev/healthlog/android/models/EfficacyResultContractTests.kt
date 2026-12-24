package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sentence of the server on what a medication did. How the block shows it comes with its page. */
class EfficacyResultContractTests {
    private val text = "Seit dem Beginn liegt der Durchschnitt 8 mmHg niedriger."

    private fun target(result: String?) = hlJson.decodeFromString<MedicationEfficacyDTO.Target>(
        """{"kind":"metric","key":"BLOOD_PRESSURE_SYS","label":"Systolisch","unit":"mmHg","primary":true,"referenceBand":null,"series":[],
            "beforeAfter":{"present":true,"reason":null,"before":{"mean":139,"count":6,"from":"2026-01-19T08:00:00Z","to":"2026-02-23T08:00:00Z"},
            "after":{"mean":131,"count":8,"from":"2026-03-02T08:00:00Z","to":"2026-04-20T08:00:00Z"},"delta":{"mean":-8,"pct":-5.8}},
            "levelShift":null,"segmented":null${if (result == null) "" else ""","result":$result"""}}""",
    )

    @Test
    fun `it is read with a direction and without one`() {
        assertEquals(EffectResult("lower", text), target("""{"direction":"lower","text":"$text"}""").result)
        val short = target("""{"direction":null,"text":" $text "}""")
        assertNull(short.result?.direction)
        assertEquals(text, short.resultText)
    }

    @Test
    fun `a server before 1_50 sends none, and the card is still there`() {
        for (old in listOf(target(null), target("null"))) {
            assertNull(old.resultText)
            assertEquals(-8.0, old.beforeAfter.delta?.mean)
        }
    }

    @Test
    fun `an odd one costs the sentence, never the card`() {
        for (odd in listOf(""""broken"""", """{"direction":7,"text":["a"]}""", """{"direction":"lower","text":"  "}""")) {
            val read = target(odd)
            assertNull(odd, read.resultText)
            assertTrue(odd, read.beforeAfter.present)
        }
        assertEquals("a direction nobody knows keeps the sentence", text, target("""{"direction":"sideways","text":"$text"}""").resultText)
    }
}
