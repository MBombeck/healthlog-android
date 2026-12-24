package dev.healthlog.android.screens.mentalhealth

import dev.healthlog.android.models.mentalhealth.CrisisResourceFallback
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.WellbeingTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/MentalHealth/MentalHealthCrisisCardLogicTests.swift. */
class MentalHealthCrisisCardLogicTests : WellbeingTest() {
    private val locales = listOf("de", "de-AT", "de-CH", "en-US", "en", "br", "pt-PT", "pt-BR", "nl-NL", "nl-BE", "nl")
    private val textMessage = "Text HOME to 741741"

    private fun link(contact: String) = MentalHealthCrisisCard.link(`for` = contact)

    @Test
    fun phoneLinesBecomeTel() {
        val lines = mapOf(
            "0800 111 0 111" to "tel:08001110111", "0800 111 0 222" to "tel:08001110222", "116 111" to "tel:116111", "116 123" to "tel:116123", "988" to "tel:988",
            "911" to "tel:911", "112" to "tel:112", "0800-0113" to "tel:08000113", "808 24 24 24" to "tel:808242424",
        )
        assertEquals(lines, lines.mapValues { link(it.key) })
    }

    @Test
    fun domainsBecomeHttps() {
        val domains = mapOf(
            "telefonseelsorge.de" to "https://telefonseelsorge.de", "krisenchat.de" to "https://krisenchat.de", "findahelpline.com" to "https://findahelpline.com",
            "FindAHelpline.com" to "https://findahelpline.com", "113.nl" to "https://113.nl", "cvv.org.br/chat" to "https://cvv.org.br/chat",
        )
        assertEquals(domains, domains.mapValues { link(it.key) })
    }

    @Test
    fun instructionsRemainPlainText() {
        for (text in listOf(textMessage, "Rufe 0800 111 0 111 an", "", "   ", "-", "113-", "/chat", ".nl")) assertNull("'$text'", link(text))
    }

    @Test
    fun contactsResolve() {
        val lines = mapOf(
            "de" to mapOf("telefonSeelsorge" to listOf("0800 111 0 111", "0800 111 0 222", "telefonseelsorge.de"), "nummerGegenKummer" to listOf("116 111"), "krisenchat" to listOf("krisenchat.de")),
            "en-US" to mapOf("lifeline988" to listOf("988"), "crisisTextLine" to listOf(textMessage)),
            "en" to mapOf("euEmotionalSupport" to listOf("116 123"), "findahelpline" to listOf("findahelpline.com")),
            "nl-NL" to mapOf("zelfmoordpreventie113" to listOf("113", "0800-0113", "113.nl")),
            "nl-BE" to mapOf("zelfmoordlijn1813" to listOf("1813", "zelfmoord1813.be")),
            "pt-PT" to mapOf("sns24" to listOf("808 24 24 24"), "sosVozAmiga" to listOf("213 544 545", "sosvozamiga.org")),
            "br" to mapOf("cvv" to listOf("188", "cvv.org.br/chat")),
            "pt-BR" to mapOf("samu" to listOf("192")),
        )
        for ((locale, wanted) in lines) {
            val set = CrisisResourceFallback.forLocale(locale).resources.associate { it.id to it.contacts }
            for ((id, contacts) in wanted) assertTrue("$locale $id: ${set[id]}", set[id].orEmpty().containsAll(contacts))
        }
    }

    @Test
    fun allBundledContactsResolve() {
        for (locale in locales) {
            for (contact in CrisisResourceFallback.forLocale(locale).resources.flatMap { it.contacts }) {
                val url = link(contact)
                if (contact == textMessage) assertNull(url) else assertTrue("$locale $contact", url.orEmpty().startsWith("tel:") || url.orEmpty().startsWith("https://"))
            }
        }
    }

    @Test
    fun resourceNames() {
        for (locale in locales) {
            for (resource in CrisisResourceFallback.forLocale(locale).resources) {
                val name = MentalHealthCrisisCard.name(`for` = resource.id)
                assertFalse("$locale ${resource.id}", name.isNullOrEmpty() || name.startsWith("mentalHealth."))
            }
        }
        assertNull(MentalHealthCrisisCard.name(`for` = "aLineThisBuildDoesNotKnow"))
    }

    @Test
    fun item9ZeroNeverFlags() {
        for (filled in 0..8) assertFalse(MentalHealthInstrument.phq9.isSafetyFlagged(items = List(9) { if (it < filled) 3 else 0 }))
    }

    @Test
    fun positiveItem9AlwaysFlags() {
        val phq9 = MentalHealthInstrument.phq9
        for (item9 in 1..3) {
            assertTrue(phq9.isSafetyFlagged(items = List(8) { 0 } + item9))
            // Also in the lowest band, below the threshold.
            assertEquals("minimal", phq9.severityBand(forTotal = item9))
        }
    }
}
