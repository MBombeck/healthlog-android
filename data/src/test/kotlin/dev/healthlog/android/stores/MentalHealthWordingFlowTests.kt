package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.QuestionnaireWording
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingFile
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Transferred from HealthLogTests/MentalHealth/MentalHealthWordingFlowTests.swift. The sentences are made up: the real ones come from a server. */
class MentalHealthWordingFlowTests : WellbeingStoreTest() {
    private val before = Locale.getDefault()

    @Before
    fun bringWording() {
        fun file(language: AppLanguage, own: Boolean) = QuestionnaireWordingCatalog.adopt(
            QuestionnaireWordingFile(
                language.rawValue,
                MentalHealthInstrument.entries.associate { instrument ->
                    val validated = !own || instrument != MentalHealthInstrument.sci
                    instrument.rawValue to QuestionnaireWording(validated = validated, stems = emptyMap(), items = listOf("${language.rawValue} one"), anchors = emptyMap())
                },
            ),
            language,
        )
        file(AppLanguage.en, own = false)
        file(AppLanguage.de, own = true)
        file(AppLanguage.nl, own = true)
    }

    @After
    fun putBack() {
        QuestionnaireWordingCatalog.forget()
        Locale.setDefault(before)
    }

    private fun store(tag: String = "de-DE", serverVersion: String? = "1.46.6"): MentalHealthStore {
        Locale.setDefault(Locale.forLanguageTag(tag))
        val defaults = InMemoryUserDefaults().apply { if (serverVersion != null) set(serverVersion, forKey = KnownServerVersion.defaultsKey) }
        val language = AppLanguage.entries.first { it.rawValue == tag.substringBefore('-') || it.serverCode == tag }
        return MentalHealthStore(MentalHealthRepository(world.api, world.outbox), QuestionnaireWordingRepository(world.api, serverDefaults = defaults), { language }, defaults)
    }

    private fun MentalHealthStore.answerAll(value: Int = 1) = repeat(activeInstrument.itemCount) { setAnswer(value, at = it) }

    private fun answer(instrument: String, wording: String?) {
        server.answer = {
            if (it.method == "POST") {
                Answer(
                    201,
                    """{"data":{"assessment":{"id":"w1","instrument":"$instrument","locale":"de-DE","version":"standard","totalScore":12,"severityBand":"belowThreshold","item9Flagged":false,
                        "crisisShownAt":null,"takenAt":"2026-11-04T08:00:00.000Z","createdAt":"2026-11-04T08:00:00.000Z"${wording?.let { word -> ""","wording":"$word"""" }.orEmpty()}},
                        "actionThreshold":16,"crisis":null},"error":null}""",
                )
            } else {
                Answer.data("""{"assessments":[]}""")
            }
        }
    }

    private fun sent(): String = checkNotNull(server.requests.single { it.method == "POST" }.body).utf8()

    /** The server has no Chinese text and answers with the English one. That is shown, and read out by an English voice. */
    @Test
    fun `where the server has no text of the language the English one is shown and spoken`() = onMain {
        val store = store("zh-CN")
        assertEquals("en one", store.activeWording?.item(0))
        assertEquals(AppLanguage.en, store.activeWordingLanguage)
        assertFalse("nothing to switch from", store.translationIsUnvalidated)
        assertEquals("as the server keeps it", AssessmentWording.originalEn, store.presentedWording)
    }

    @Test
    fun sciGermanTranslationAndSwitch() {
        val store = store()
        store.begin(MentalHealthInstrument.sci)
        assertTrue(store.translationIsUnvalidated)
        assertEquals("de one", store.activeWording?.item(0))
        store.toggleEnglishOriginal()
        assertEquals(AppLanguage.en, store.activeWordingLanguage)
        assertEquals("en one", store.activeWording?.item(0))
        // Every new check-in starts in the language of the person.
        store.begin(MentalHealthInstrument.sci)
        assertFalse(store.showsEnglishOriginal)
    }

    @Test
    fun validatedTextHasNoSwitch() {
        for (tag in listOf("de-DE", "en-US", "nl-NL")) {
            val store = store(tag)
            for (instrument in listOf(MentalHealthInstrument.phq9, MentalHealthInstrument.gad7, MentalHealthInstrument.who5)) {
                store.begin(instrument)
                store.toggleEnglishOriginal()
                assertFalse("$tag ${instrument.rawValue}", store.translationIsUnvalidated || store.showsEnglishOriginal)
            }
        }
    }

    /** An older server would refuse a field it does not know. */
    private fun originalIsNamed(serverVersion: String?, isSent: Boolean) = onMain {
        val store = store(serverVersion = serverVersion)
        answer("SCI", wording = if (isSent) "original_en" else null)
        store.begin(MentalHealthInstrument.sci)
        store.toggleEnglishOriginal()
        store.answerAll()
        store.submit()
        assertEquals("$serverVersion", isSent, """"englishOriginal":true""" in sent())
        assertTrue(sent(), """"locale":"de-DE"""" in sent())
        assertEquals(AssessmentWording.originalEn, store.result?.wording)
    }

    @Test
    fun originalIsNamedToTheFirstServerThatKeepsIt() = originalIsNamed("1.46.0", isSent = true)

    @Test
    fun originalIsNamedToANewerServer() = originalIsNamed("1.47.0", isSent = true)

    @Test
    fun originalIsNotNamedToAnOlderServer() = originalIsNamed("1.45.9", isSent = false)

    @Test
    fun originalIsNotNamedToAnUnknownServer() = originalIsNamed(null, isSent = false)

    @Test
    fun translationSendsNoFlag() = onMain {
        val store = store("nl-BE")
        answer("SCI", wording = "unvalidated_translation")
        store.begin(MentalHealthInstrument.sci)
        store.answerAll()
        store.submit()
        assertFalse(sent(), "englishOriginal" in sent())
        assertTrue(sent(), """"locale":"nl-BE"""" in sent())
        assertEquals(AssessmentWording.unvalidatedTranslation, store.result?.wording)
    }

    /** Then the result says what the form showed. */
    @Test
    fun olderServerFallsBackToShownWording() = onMain {
        val store = store(serverVersion = "1.45.0")
        answer("SCI", wording = null)
        store.begin(MentalHealthInstrument.sci)
        store.answerAll()
        store.submit()
        assertEquals(AssessmentWording.unvalidatedTranslation, store.result?.wording)
        answer("GAD7", wording = null)
        store.begin(MentalHealthInstrument.gad7)
        store.answerAll()
        store.submit()
        assertEquals(AssessmentWording.validated, store.result?.wording)
    }

    /** Without the server the numbers of the country the phone is in. */
    @Test
    fun offlineCrisisFollowsRegion() = onMain {
        server.answer = { Answer(503, "{}") }
        for ((tag, line) in listOf("nl-BE" to "1813", "nl-NL" to "113", "de-AT" to "142", "en-US" to "988", "de-DE" to "0800 111 0 111")) {
            val store = store(tag)
            store.begin(MentalHealthInstrument.phq9)
            store.answerAll()
            store.submit()
            assertTrue(tag, store.result?.crisis?.resources.orEmpty().any { line in it.contacts })
        }
    }
}
