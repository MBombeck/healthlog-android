package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.stores.WellbeingStoreTest
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the questionnaires come from the server or not at all. Every sentence here is made up. */
class QuestionnaireWordingRepositoryTest : WellbeingStoreTest() {
    private val offering = InMemoryUserDefaults().apply { set(listOf(QuestionnaireWordingRepository.capability), forKey = KnownServerVersion.capabilitiesDefaultsKey) }

    @After
    fun forget() = QuestionnaireWordingCatalog.forget()

    private fun file(language: String) = Answer.data(
        """{"language":"$language","instruments":{"GAD7":{"validated":true,"source":"made up","stems":{"period":"stem $language"},"items":["item $language"],"anchors":{"all":{"0":"never"}},"functional":null}}}""",
    )

    private fun item(language: AppLanguage) = MentalHealthInstrument.gad7.wording(`in` = language)?.item(0)

    @Test
    fun `a server that does not offer them is not asked`() = onMain {
        val repo = QuestionnaireWordingRepository(world.api, serverDefaults = InMemoryUserDefaults())
        assertFalse(repo.isOffered)
        assertFalse(repo.load(AppLanguage.de))
        assertTrue(server.requests.isEmpty())
        assertNull(item(AppLanguage.de))
    }

    /** The original stands beside a translation, so that a person can read what was translated. */
    @Test
    fun `the language of the person and the original are read once`() = onMain {
        server.answer = { file(checkNotNull(it.url.queryParameter("locale"))) }
        val repo = QuestionnaireWordingRepository(world.api, serverDefaults = offering)
        assertTrue(repo.load(AppLanguage.de))
        assertTrue(repo.load(AppLanguage.de))
        assertEquals(listOf("locale=de", "locale=en"), server.requests.map { it.url.query })
        assertEquals("item de", item(AppLanguage.de))
        assertEquals("item en", item(AppLanguage.en))
    }

    /** The page waits only until there are words. Shown before the original is read, the translation would stop that read, and the switch to it led to a page that waits. */
    @Test
    fun `nothing is shown before both are read`() = onMain {
        var shownEarly = false
        server.answer = {
            shownEarly = shownEarly || QuestionnaireWordingCatalog.has(AppLanguage.de) || QuestionnaireWordingCatalog.has(AppLanguage.en)
            file(checkNotNull(it.url.queryParameter("locale")))
        }
        assertTrue(QuestionnaireWordingRepository(world.api, serverDefaults = offering).load(AppLanguage.de))
        assertFalse(shownEarly)
    }

    @Test
    fun `an answer in another language is not taken for the one that was asked for`() = onMain {
        server.answer = { file("en") }
        assertTrue(QuestionnaireWordingRepository(world.api, serverDefaults = offering).load(AppLanguage.ko))
        assertNull(item(AppLanguage.ko))
        assertEquals("item en", item(AppLanguage.en))
    }

    /** The server knows the language as `zh-CN`, and has only the English text for it so far. */
    @Test
    fun `for Chinese the English text is shown until the server has its own`() = onMain {
        server.answer = { file("en") }
        val repo = QuestionnaireWordingRepository(world.api, serverDefaults = offering)
        assertTrue(repo.load(AppLanguage.zhHans))
        assertEquals(listOf("locale=zh-CN", "locale=en"), server.requests.map { it.url.query })
        assertNull(item(AppLanguage.zhHans))
        assertEquals("item en", item(AppLanguage.en))

        server.answer = { file(checkNotNull(it.url.queryParameter("locale"))) }
        assertTrue(repo.load(AppLanguage.zhHans))
        assertEquals("item zh-CN", item(AppLanguage.zhHans))
    }

    /** Two answers in the shape of the server's contract, every text made up. The Chinese one is in English and says so. */
    @Test
    fun `the answer of the server is read whole`() = onMain {
        for ((name, language) in listOf("de" to AppLanguage.de, "zh-CN" to AppLanguage.en)) {
            QuestionnaireWordingCatalog.forget()
            val text = checkNotNull(javaClass.getResource("/wording/$name.json")).readText()
            server.answer = { Answer(200, text) }
            val asked = AppLanguage.entries.single { it.serverCode == name }
            assertTrue(QuestionnaireWordingRepository(world.api, serverDefaults = offering).load(asked))
            for (instrument in MentalHealthInstrument.entries) {
                val wording = checkNotNull(instrument.wording(`in` = language)) { "$name ${instrument.rawValue}" }
                assertEquals(instrument.itemCount, wording.items.size)
                assertFalse("$name ${instrument.rawValue}: whose it is", wording.attribution.isNullOrEmpty())
                assertEquals("$name ${instrument.rawValue}: a source for a validated text only", wording.validated, wording.source != null)
                assertEquals(instrument.showsFunctionalFollowUp, wording.functional != null)
                for (index in 0 until instrument.itemCount) {
                    assertTrue("stem ${instrument.stemIDs[index]}", !wording.stem(instrument.stemIDs[index]).isNullOrEmpty())
                    for (value in instrument.optionOrder) {
                        assertTrue("$name ${instrument.rawValue} $index $value", !wording.anchor(instrument.anchorGroup(forItem = index), value).isNullOrEmpty())
                    }
                }
            }
            assertEquals(name != "de", MentalHealthInstrument.sci.wording(`in` = language)?.validated)
        }
    }

    /** The server refuses a language it does not know. */
    @Test
    fun `a language that is refused leaves the English text`() = onMain {
        server.answer = { if (it.url.queryParameter("locale") == "en") file("en") else Answer(422, """{"data":null,"error":"Invalid option"}""") }
        assertTrue(QuestionnaireWordingRepository(world.api, serverDefaults = offering).load(AppLanguage.zhHans))
        assertEquals("item en", item(AppLanguage.en))
    }

    /** The key as the server spells it: another one leads to the browser. */
    @Test
    fun `only the server's own key offers them`() {
        fun offers(vararg features: String) =
            QuestionnaireWordingRepository(world.api, serverDefaults = InMemoryUserDefaults().apply { set(features.toList(), forKey = KnownServerVersion.capabilitiesDefaultsKey) }).isOffered
        assertTrue(offers("mental-health.wording"))
        assertFalse(offers("mentalHealth.wording", "medication.dose-state"))
    }

    /** What was read before is there without a connection too. */
    @Test
    fun `the cache holds them for the next start`() = onMain {
        val cache = cache()
        server.answer = { file(checkNotNull(it.url.queryParameter("locale"))) }
        assertTrue(QuestionnaireWordingRepository(world.api, cache, offering).load(AppLanguage.de))
        QuestionnaireWordingCatalog.forget()
        server.answer = { Answer(503) }
        assertTrue(QuestionnaireWordingRepository(world.api, cache, offering).load(AppLanguage.de))
        assertEquals("item de", item(AppLanguage.de))
    }

    @Test
    fun `without an answer there is nothing to show`() = onMain {
        server.answer = { Answer(503) }
        assertFalse(QuestionnaireWordingRepository(world.api, serverDefaults = offering).load(AppLanguage.de))
    }
}
