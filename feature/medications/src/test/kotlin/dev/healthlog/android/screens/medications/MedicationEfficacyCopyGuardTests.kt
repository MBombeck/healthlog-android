package dev.healthlog.android.screens.medications

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page about a medication and a value shows what goes together. It never says that something works, or what to do about a dose. */
class MedicationEfficacyCopyGuardTests {
    private val banned = listOf(
        "works", "work", "working", "effective", "effectively", "ineffective", "cure", "cures", "cured", "heal", "heals", "healed",
        "improve", "improved", "improves", "improvement", "worsen", "worsens", "worsened", "better", "worse",
        "increase", "decrease", "reduce", "raise", "lower", "success", "successful",
        "wirksam", "unwirksam", "anschlägt", "heilt", "verbessert", "verschlechtert", "erhöhen", "senken", "absetzen",
    )

    private fun texts(folder: String): Map<String, String> {
        val file = File("../../designsystem/src/main/res/$folder/strings_ios.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
        return (0 until nodes.length).map { nodes.item(it) }.filter { it.attributes?.getNamedItem("name")?.nodeValue?.startsWith("med_wirkung_") == true }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    @Test
    fun `no text of it promises an effect or advises on a dose, in English and in German`() {
        val words = Regex("(?<![\\p{L}\\p{N}_])(?:${banned.joinToString("|")})(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
        for (folder in listOf("values", "values-de")) {
            val texts = texts(folder)
            assertTrue("$folder has ${texts.size}", texts.size >= 20)
            assertEquals(folder, emptyMap<String, String>(), texts.filterValues { words.containsMatchIn(it) })
        }
        assertTrue("the pattern finds what it looks for", words.containsMatchIn("Die Dosis senken."))
    }
}
