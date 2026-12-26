package dev.healthlog.android.screens.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names and the seeds. That every text exists in every language is asked of the resources, in `LabTextsTests` of :feature:charts. */
class BiomarkerExplainerTests {
    @Test
    fun `names and other spellings lead to their slug, in German, English and Dutch`() {
        for ((name, slug) in listOf(
            "ApoB" to "apob", "Apolipoprotein B" to "apob", "Lp(a)" to "lp-a", "Lipoprotein(a)" to "lp-a", "Omega-3-Index" to "omega-3-index",
            "Omega-3 index" to "omega-3-index", "Nüchtern-Insulin" to "fasting-insulin", "Fasting insulin" to "fasting-insulin", "HOMA-IR" to "homa-ir",
            "HOMA" to "homa-ir", "Totaal cholesterol" to "total-cholesterol", "Triglyceriden" to "triglycerides", "Nuchtere glucose" to "fasting-glucose",
            "Bloedsuiker" to "fasting-glucose", "Nuchter insuline" to "fasting-insulin", "Vrij T4" to "ft4", "Ferritine" to "ferritin",
            "Transferrineverzadiging" to "transferrin-saturation", "Vitamine D" to "vitamin-d", "Foliumzuur" to "folate", "C-reactief proteïne" to "hs-crp",
            "Hemoglobine" to "hemoglobin", "Hematocriet" to "hematocrit", "Witte bloedcellen" to "wbc", "Bloedplaatjes" to "platelets", "ALT (GPT)" to "alt",
        )) assertEquals(name, slug, BiomarkerExplainer.slug(forName = name))
        assertNull(BiomarkerExplainer.slug(forName = "unknown-thing"))
        assertNull(BiomarkerExplainer.catalogExplainer(forName = "Zzzz Unknownmarker"))
    }

    @Test
    fun `a marker keeps its text under the name the catalogue gave it, and the scan does not guess`() {
        val names = BiomarkerExplainer.seedNames { if (it.slug == "fasting-glucose") "Глюкоза\u00A0натощак" else it.slug }
        assertEquals("fasting-glucose", BiomarkerExplainer.slug(ofMarkerNamed = "Глюкоза натощак", seedNames = names))
        assertEquals("a name of an older app", "fasting-glucose", BiomarkerExplainer.slug(ofMarkerNamed = "Глюкоза", seedNames = names))
        assertNull(BiomarkerExplainer.slug(forName = "Глюкоза"))
        assertNull("the tests of eye and ear have no text", BiomarkerExplainer.slug(ofMarkerNamed = "sphere-right", seedNames = names))
    }

    @Test
    fun `48 seeds, each once, in twelve panels, no bound the wrong way round`() {
        val all = BiomarkerSeedCatalog.all
        assertEquals(48, all.size)
        assertEquals(48, all.map { it.slug }.toSet().size)
        assertEquals(BiomarkerSeedPanel.entries, BiomarkerSeedPanel.entries.filter { BiomarkerSeedCatalog.seeds(`in` = it).isNotEmpty() })
        assertTrue(all.all { seed -> seed.lowerBound == null || seed.upperBound == null || seed.lowerBound < seed.upperBound })
        assertEquals(all.filter { it.hasExplainer }.map { it.slug }, all.map { it.slug }.filter { it in BiomarkerExplainer.knownSlugs })
        assertEquals("hearing-250-right", BiomarkerSeedCatalog.seed(slug = "hearing-250-right")?.id)
    }
}
