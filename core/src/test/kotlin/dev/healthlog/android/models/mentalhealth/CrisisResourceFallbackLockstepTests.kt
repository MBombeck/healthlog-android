package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Transferred from HealthLogTests/MentalHealth/CrisisResourceFallbackLockstepTests.swift
 * of iOS 1.7.3, which holds the same numbers against the server. They are written out
 * a second time on purpose: a number changed by mistake has to fail here.
 */
class CrisisResourceFallbackLockstepTests {
    private fun set(emergency: String, vararg resources: Pair<String, List<String>>) = CrisisResourceSet(emergency, resources.map { (id, contacts) -> CrisisResource(id, contacts) })

    private val international = set(
        "112",
        "findahelpline" to listOf("findahelpline.com"),
        "euEmotionalSupport" to listOf("116 123"),
    )
    private val germanSpeaking = set(
        "112",
        "telefonSeelsorge" to listOf("0800 111 0 111", "0800 111 0 222", "telefonseelsorge.de"),
        "nummerGegenKummer" to listOf("116 111"),
        "krisenchat" to listOf("krisenchat.de"),
        "telefonSeelsorgeAt" to listOf("142", "telefonseelsorge.at"),
        "dargeboteneHand" to listOf("143", "143.ch"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val germany = set(
        "112",
        "telefonSeelsorge" to listOf("0800 111 0 111", "0800 111 0 222", "telefonseelsorge.de"),
        "nummerGegenKummer" to listOf("116 111"),
        "krisenchat" to listOf("krisenchat.de"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val southKorea = set(
        "119",
        "suicidePrevention109" to listOf("109"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val unitedStates = set(
        "911",
        "lifeline988" to listOf("988"),
        "crisisTextLine" to listOf("Text HOME to 741741"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val brazil = set(
        "192",
        "cvv" to listOf("188", "cvv.org.br/chat"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val portugal = set(
        "112",
        "sns24" to listOf("808 24 24 24"),
        "sosVozAmiga" to listOf("213 544 545", "sosvozamiga.org"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val portugueseSpeaking = set(
        "112",
        "findahelpline" to listOf("findahelpline.com"),
        "cvv" to listOf("188", "cvv.org.br/chat"),
        "samu" to listOf("192"),
        "sns24" to listOf("808 24 24 24"),
        "sosVozAmiga" to listOf("213 544 545", "sosvozamiga.org"),
    )
    private val netherlands = set(
        "112",
        "zelfmoordpreventie113" to listOf("113", "0800-0113", "113.nl"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val belgium = set(
        "112",
        "zelfmoordlijn1813" to listOf("1813", "zelfmoord1813.be"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val dutchSpeaking = set(
        "112",
        "zelfmoordpreventie113" to listOf("113", "0800-0113", "113.nl"),
        "zelfmoordlijn1813" to listOf("1813", "zelfmoord1813.be"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val france = set(
        "112",
        "numero3114" to listOf("3114", "3114.fr"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val italy = set(
        "112",
        "telefonoAmico" to listOf("02 2327 2327", "telefonoamico.it"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val poland = set(
        "112",
        "telefonZaufania116123" to listOf("116 123"),
        "telefonZaufania116111" to listOf("116 111", "116111.pl"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val mainlandChina = set(
        "120",
        "psychologicalAssistance12356" to listOf("12356"),
        "findahelpline" to listOf("findahelpline.com"),
    )
    private val austria = set("112", "telefonSeelsorgeAt" to listOf("142", "telefonseelsorge.at"), "findahelpline" to listOf("findahelpline.com"))
    private val switzerland = set("112", "dargeboteneHand" to listOf("143", "143.ch"), "findahelpline" to listOf("findahelpline.com"))

    private fun directoryOnly(emergency: String) = set(emergency, "findahelpline" to listOf("findahelpline.com"))

    private fun leads(vararg tags: String?, to: CrisisResourceSet) = assertEquals(tags.associateWith { to }, tags.associateWith { CrisisResourceFallback.forLocale(it) })

    @Test
    fun germanSpeakingCountries() {
        leads("de", "DE", "de-LU", "de_SE", "de-Latn", to = germanSpeaking)
        leads("de-DE", "de_DE", "de-de", "en-DE", "nl-DE", "ko-DE", to = germany)
        leads("de-AT", "de_AT", "at", "AT", "DE-AT", "en-AT", to = austria)
        leads("de-CH", "de_CH", "ch", "CH", "DE-CH", "fr-CH", "it-CH", to = switzerland)
    }

    @Test
    fun unitedStatesOfAmerica() = leads("en-us", "en-US", "en_us", "en_US", "en_US_POSIX", "us", "US", "es-US", "ko-US", to = unitedStates)

    @Test
    fun everythingElseIsInternational() =
        leads(null, "en", "en-GB", "en-CA", "en-AU", "es", "es-ES", "es-MX", "ru", "ru-RU", "zh", "", "  ", "xx", "german", "brazil", "nlx", "kor", "korea", "123", "\uD83D\uDE91", to = international)

    /** The numbers of Brazil do not connect in Portugal, so nobody with a Portuguese text gets them alone. */
    @Test
    fun portuguese() {
        leads("br", "BR", "en-BR", to = brazil)
        leads("pt-PT", "pt_PT", "pt-pt", "PT-PT", "pt_PT_x", "en-PT", to = portugal)
        leads("pt", "pt-BR", "pt_BR", "pt-AO", "pt-MZ", to = portugueseSpeaking)
        for (language in AppLanguage.entries) {
            val set = CrisisResourceFallback.forLocale(language.regionTag(region = "PT"))
            assertEquals(language.rawValue, "112", set.emergencyNumber)
            assertTrue(language.rawValue, set != brazil && set.resources.any { it.id == "findahelpline" })
        }
    }

    @Test
    fun dutch() {
        leads("nl-NL", "nl_NL", "NL-nl", "en-NL", to = netherlands)
        leads("nl-BE", "nl_BE", "be", "BE", "nl_BE_x", "en-BE", "fr-BE", to = belgium)
        leads("nl", "NL", "nl-SR", "nl_AW", to = dutchSpeaking)
    }

    @Test
    fun korean() {
        leads("ko", "KO", "ko-KR", "ko_KR", "en-KR", "kr", "KR", "ko-JP", "ko-Kore", "ko-GB", " ko-KR ", to = southKorea)
    }

    @Test
    fun theCountriesOfServer151() {
        leads("fr", "FR", "fr-FR", "fr_FR", "en-FR", "fr-CA", to = france)
        leads("it", "it-IT", "it_IT", "en-IT", "de_IT", to = italy)
        leads("pl", "pl-PL", "pl_PL", "de-PL", to = poland)
        leads("zh-CN", "zh_CN", "zh-Hans-CN", "en-CN", to = mainlandChina)
        leads("zh-TW", "zh-Hant-TW", to = directoryOnly("119"))
        leads("zh-HK", "zh-MO", to = directoryOnly("999"))
    }

    /** The tag the app sends, with the region of the phone. */
    @Test
    fun theRegionOfThePhonePicksTheCountry() {
        fun contacts(language: AppLanguage, region: String?) = CrisisResourceFallback.forLocale(language.regionTag(region = region)).resources.flatMap { it.contacts }
        assertTrue("1813" in contacts(AppLanguage.nl, "BE") && "113" !in contacts(AppLanguage.nl, "BE"))
        assertTrue("113" in contacts(AppLanguage.nl, "NL") && "1813" !in contacts(AppLanguage.nl, "NL"))
        assertTrue(contacts(AppLanguage.nl, null).containsAll(listOf("113", "1813")))
        assertTrue("142" in contacts(AppLanguage.de, "AT") && "0800 111 0 111" !in contacts(AppLanguage.de, "AT"))
        assertTrue(contacts(AppLanguage.de, null).containsAll(listOf("0800 111 0 111", "142", "143")))
        assertTrue("988" in contacts(AppLanguage.en, "US") && "988" in contacts(AppLanguage.es, "US"))
        assertTrue("109" in contacts(AppLanguage.ko, null))
    }

    @Test
    fun everySetCanBeActedOn() {
        for ((region, set) in CrisisResourceFallback.byRegion) {
            assertFalse(region, set.emergencyNumber.isEmpty() || set.resources.isEmpty())
            assertTrue(region, set.resources.all { resource -> resource.id.isNotEmpty() && resource.contacts.isNotEmpty() && resource.contacts.none { it.isBlank() } })
        }
    }
}
