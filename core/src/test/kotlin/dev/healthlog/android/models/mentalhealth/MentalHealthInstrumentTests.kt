package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.AppLanguage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Transferred from HealthLogTests/Models/MentalHealthInstrumentTests.swift. The links of the crisis card are in `MentalHealthCrisisCardLogicTests`. */
class MentalHealthInstrumentTests {
    private val phq9 = MentalHealthInstrument.phq9
    private val gad7 = MentalHealthInstrument.gad7
    private val who5 = MentalHealthInstrument.who5
    private val sci = MentalHealthInstrument.sci

    /** What a server hands out: a published German text of the WHO-5, and a German SCI of HealthLog's own. No question in it is real. */
    @Before
    fun fetchWording() {
        fun wording(validated: Boolean) = QuestionnaireWording(validated = validated, stems = emptyMap(), items = listOf("made up"), anchors = emptyMap())
        QuestionnaireWordingCatalog.adopt(QuestionnaireWordingFile("de", mapOf("WHO5" to wording(true), "SCI" to wording(false))), AppLanguage.de)
        QuestionnaireWordingCatalog.adopt(QuestionnaireWordingFile("en", mapOf("SCI" to wording(true))), AppLanguage.en)
    }

    @After
    fun forgetWording() = QuestionnaireWordingCatalog.forget()

    private fun bands(instrument: MentalHealthInstrument, vararg expected: Pair<Int, String>) =
        assertEquals(expected.toList(), expected.map { (total, _) -> total to instrument.severityBand(forTotal = total) })

    @Test
    fun itemCounts() {
        assertEquals(9, phq9.itemCount)
        assertEquals(7, gad7.itemCount)
        assertEquals(27, phq9.maxScore)
        assertEquals(21, gad7.maxScore)
    }

    @Test
    fun actionThreshold() {
        assertEquals(10, phq9.actionThreshold)
        assertEquals(10, gad7.actionThreshold)
    }

    @Test
    fun scoreTotal() {
        assertEquals(13, phq9.scoreTotal(items = listOf(1, 2, 3, 0, 1, 2, 3, 0, 1)))
        assertEquals(0, gad7.scoreTotal(items = listOf(0, 0, 0, 0, 0, 0, 0)))
        assertEquals(21, gad7.scoreTotal(items = listOf(3, 3, 3, 3, 3, 3, 3)))
    }

    @Test
    fun phq9Bands() = bands(
        phq9, 0 to "minimal", 4 to "minimal", 5 to "mild", 9 to "mild", 10 to "moderate", 14 to "moderate", 15 to "modSevere", 19 to "modSevere", 20 to "severe", 27 to "severe",
    )

    @Test
    fun gad7Bands() = bands(gad7, 0 to "minimal", 4 to "minimal", 5 to "mild", 9 to "mild", 10 to "moderate", 14 to "moderate", 15 to "severe", 21 to "severe")

    @Test
    fun phq9SafetyFlag() {
        assertTrue(phq9.isSafetyFlagged(items = List(8) { 0 } + 1))
        assertFalse(phq9.isSafetyFlagged(items = listOf(3, 3, 3, 3, 3, 0, 0, 0, 0)))
        assertTrue(phq9.isSafetyFlagged(items = List(8) { 0 } + 3))
    }

    @Test
    fun gad7NeverFlags() {
        assertNull(gad7.safetyItemIndex)
        assertFalse(gad7.isSafetyFlagged(items = listOf(3, 3, 3, 3, 3, 3, 3)))
    }

    @Test
    fun who5Structure() {
        assertEquals("WHO5", who5.rawValue)
        assertEquals("who5", who5.keySegment)
        assertEquals(5, who5.itemCount)
        assertEquals(5, who5.itemMax)
        assertEquals(100, who5.maxScore)
        assertEquals(4, who5.scoreMultiplier)
        assertTrue(who5.higherIsBetter)
        assertEquals(50, who5.actionThreshold)
        assertEquals(listOf(5, 4, 3, 2, 1, 0), who5.optionOrder)
        assertNull(who5.optionGroups)
        assertEquals("all", who5.anchorGroup(forItem = 0))
        assertEquals(List(5) { "period" }, who5.stemIDs)
        assertFalse(who5.showsFunctionalFollowUp)
        assertTrue(who5.hasValidatedItems(locale = "de-DE"))
    }

    @Test
    fun who5NoSafetyItem() {
        assertNull(who5.safetyItemIndex)
        assertFalse(who5.isSafetyFlagged(items = listOf(5, 5, 5, 5, 5)))
        assertFalse(who5.isSafetyFlagged(items = listOf(0, 0, 0, 0, 0)))
    }

    @Test
    fun who5ScoreTotal() {
        assertEquals(0, who5.scoreTotal(items = listOf(0, 0, 0, 0, 0)))
        assertEquals(100, who5.scoreTotal(items = listOf(5, 5, 5, 5, 5)))
        assertEquals(48, who5.scoreTotal(items = listOf(3, 3, 3, 2, 1)))
    }

    @Test
    fun who5Bands() = bands(who5, 0 to "low", 48 to "low", 50 to "low", 52 to "good", 100 to "good")

    @Test
    fun directionAwareFollowUp() {
        assertTrue(who5.needsFollowUp(forTotal = 48))
        assertTrue(who5.needsFollowUp(forTotal = 0))
        assertFalse(who5.needsFollowUp(forTotal = 52))
        assertFalse(who5.needsFollowUp(forTotal = 100))
        assertTrue(phq9.needsFollowUp(forTotal = 10))
        assertFalse(phq9.needsFollowUp(forTotal = 9))
        assertTrue(gad7.needsFollowUp(forTotal = 21))
    }

    /** The licence of each questionnaire asks for these words. */
    @Test
    fun attribution() {
        assertEquals(
            "Developed by Drs. Robert L. Spitzer, Janet B.W. Williams, Kurt Kroenke and colleagues, with an educational grant from Pfizer Inc. " +
                "No permission required to reproduce, translate, display or distribute.",
            phq9.attribution,
        )
        assertEquals(phq9.attribution, gad7.attribution)
        assertEquals(
            "World Health Organization. The World Health Organization-Five Well-Being Index (WHO-5). Geneva: World Health Organization; 2024. " +
                "Licence: CC BY-NC-SA 3.0 IGO. WHO does not endorse this application.",
            who5.attribution,
        )
        assertEquals(
            "Espie CA, Kyle SD, Hames P, et al. The Sleep Condition Indicator: a clinical screening tool to evaluate insomnia disorder. " +
                "BMJ Open 2014;4:e004183. © Sleepio Limited; free for non-commercial use (CC BY-NC).",
            sci.attribution,
        )
        assertTrue(phq9.showsFunctionalFollowUp)
        assertFalse(gad7.showsFunctionalFollowUp)
        assertFalse(who5.showsFunctionalFollowUp)
    }

    @Test
    fun sciStructure() {
        assertEquals("SCI", sci.rawValue)
        assertEquals("sci", sci.keySegment)
        assertEquals(8, sci.itemCount)
        assertEquals(4, sci.itemMax)
        assertEquals(32, sci.maxScore)
        assertEquals(1, sci.scoreMultiplier)
        assertTrue(sci.higherIsBetter)
        assertEquals(listOf(4, 3, 2, 1, 0), sci.optionOrder)
        assertEquals(listOf("duration", "duration", "nights", "quality", "impact", "impact", "impact", "problemDuration"), sci.optionGroups)
        assertEquals(listOf("night", "night", "night", "night", "impact", "impact", "impact", "finally"), sci.stemIDs)
        assertEquals("duration", sci.anchorGroup(forItem = 0))
        assertEquals("nights", sci.anchorGroup(forItem = 2))
        assertEquals("problemDuration", sci.anchorGroup(forItem = 7))
        assertEquals(List(9) { "period" }, phq9.stemIDs)
        assertEquals("all", phq9.anchorGroup(forItem = 8))
    }

    @Test
    fun sciScoringAndBands() {
        assertEquals(0, sci.scoreTotal(items = List(8) { 0 }))
        assertEquals(32, sci.scoreTotal(items = List(8) { 4 }))
        bands(sci, 0 to "belowThreshold", 16 to "belowThreshold", 17 to "aboveThreshold", 32 to "aboveThreshold")
        assertEquals(16, sci.actionThreshold)
        assertTrue(sci.needsFollowUp(forTotal = 16))
        assertFalse(sci.needsFollowUp(forTotal = 17))
    }

    @Test
    fun sciLocaleAndSafety() {
        assertNull(sci.safetyItemIndex)
        assertFalse(sci.isSafetyFlagged(items = List(8) { 4 }))
        assertFalse(sci.showsFunctionalFollowUp)
        assertEquals(setOf("en"), sci.validatedItemLocales)
        assertTrue(sci.hasValidatedItems(locale = "en-US"))
        assertFalse(sci.hasValidatedItems(locale = "de-DE"))
    }

    @Test
    fun crisisFallbackResolution() {
        fun lines(locale: String?) = CrisisResourceFallback.forLocale(locale).resources.map { it.id }
        assertEquals("112", CrisisResourceFallback.forLocale("de").emergencyNumber)
        assertTrue("telefonSeelsorge" in lines("de"))
        assertTrue("telefonSeelsorge" in lines("de_DE"))
        assertEquals("911", CrisisResourceFallback.forLocale("en-US").emergencyNumber)
        assertTrue("lifeline988" in lines("en-US"))
        assertEquals("112", CrisisResourceFallback.forLocale("en").emergencyNumber)
        assertTrue("euEmotionalSupport" in lines("en"))
        assertFalse("lifeline988" in lines("en"))
        assertEquals("112", CrisisResourceFallback.forLocale(null).emergencyNumber)
    }
}
