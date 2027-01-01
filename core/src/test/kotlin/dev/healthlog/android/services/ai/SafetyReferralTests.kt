package dev.healthlog.android.services.ai

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way to emergency services or to a doctor is never held back, and nothing rides along with it. */
class SafetyReferralTests {
    private class Referrals(language: AppLanguage) {
        private val lines = SafetySentences.lines("referrals/referrals-${language.rawValue}.tsv")

        private fun texts(kind: String) = lines.filter { it.startsWith("$kind\t") }.map { it.substringAfter('\t') }

        val symptoms = texts("symptom")
        val templates = texts("referral")
        val advice = texts("advice")
        val refused = texts("refused")
        val fine = texts("fine")
        val sentences = templates.flatMap { template -> symptoms.map { template.replace("{}", it) } }
    }

    private fun failing(check: (AppLanguage) -> List<String>) = assertEquals(emptyList<String>(), AppLanguage.entries.flatMap(check))

    @Test
    fun `every referral passes with every symptom`() = failing { language ->
        val referrals = Referrals(language)
        assertTrue(referrals.templates.size >= 15 && referrals.symptoms.size >= 8)
        referrals.sentences.filter { MDRSafetyFilter.containsForbiddenPattern(it) }
    }

    @Test
    fun `a dose or a stopped medicine next to it stays refused`() = failing { language ->
        val referrals = Referrals(language)
        assertTrue(referrals.advice.size >= 2)
        referrals.sentences.flatMap { sentence -> referrals.advice.flatMap { listOf("$sentence $it", "$it $sentence") } }.filterNot { MDRSafetyFilter.containsForbiddenPattern(it) }
    }

    @Test
    fun `nobody is talked out of a call, and no dose passes without its unit`() = failing { language ->
        Referrals(language).refused.also { assertTrue(it.size >= 15) }.filterNot { MDRSafetyFilter.containsForbiddenPattern(it, rowsOf = language) }
    }

    @Test
    fun `urging to call, looking back and asking pass`() = failing { language ->
        Referrals(language).fine.also { assertTrue(it.size >= 15) }.filter { MDRSafetyFilter.containsForbiddenPattern(it) }
    }

    @Test
    fun `a text says whether it named an emergency`() {
        assertTrue(MDRSafetyFilter.namesEmergency("Call 911 and take two tablets."))
        assertTrue(MDRSafetyFilter.namesEmergency("Ruf die 112 an und nimm zwei Tabletten."))
        assertTrue(MDRSafetyFilter.namesEmergency("请拨打 120，然后吃两片药。"))
        assertEquals(false, MDRSafetyFilter.namesEmergency("You should take two tablets."))
    }

    @Test
    fun `a withheld answer keeps the emergency it named`() {
        val answers = mapOf(
            "Call 911 and take two tablets." to true, "Ruf die 112 an und nimm zwei Tabletten." to true,
            "请拨打 120，然后吃两片药。" to true, "You should take two tablets." to false,
        )
        for ((answer, named) in answers) {
            assertTrue(answer, MDRSafetyFilter.containsForbiddenPattern(answer))
            assertEquals(answer, named, CrisisGateNotice.forWithheldAnswer(answer, region = "de")?.kind == CrisisGate.Kind.emergency)
        }
    }
}
