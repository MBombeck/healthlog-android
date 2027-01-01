package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.healthlog.android.models.HealthScoreBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HLScoreRingTests {
    @Test
    fun `the band is the server's, and an unknown one is none`() {
        assertEquals(
            listOf(HLScoreBand.good, HLScoreBand.fair, HLScoreBand.low, HLScoreBand.good, null, null),
            listOf("green", "yellow", "red", "GREEN", "balanced", null).map(HLScoreBand::of),
        )
        assertEquals(HLScoreRingTone.Neutral, HLScoreRingTone.resolve("balanced", hasValue = true))
        assertEquals(HLScoreRingTone.Neutral, HLScoreRingTone.resolve(null, hasValue = true))
        assertEquals(HLScoreRingTone.Band(HLScoreBand.low), HLScoreRingTone.resolve("red", hasValue = true))
    }

    @Test
    fun `without a value the ring is empty, a value of an earlier day shows the track alone`() {
        assertEquals(HLScoreRingTone.Empty, HLScoreRingTone.resolve("green", hasValue = false))
        assertEquals(HLScoreRingTone.Empty, HLScoreRingTone.resolve("green", hasValue = false, isFromToday = false))
        assertEquals(HLScoreRingTone.NotToday, HLScoreRingTone.resolve("green", hasValue = true, isFromToday = false))
        assertNull(HLScoreRingTone.NotToday.band)
        assertTrue(HLScoreRingTone.NotToday.showsTrackOnly && HLScoreRingTone.Empty.showsTrackOnly)
        assertFalse(HLScoreRingTone.Neutral.showsTrackOnly || HLScoreRingTone.Band(HLScoreBand.low).showsTrackOnly)
    }

    @Test
    fun `the arc and the number take the colour of the band, amber darker as text`() {
        assertEquals(HLScoreBandPalette.good, HLScoreBandPalette.arcToken(HLScoreRingTone.Band(HLScoreBand.good)))
        for (tone in listOf(HLScoreRingTone.Neutral, HLScoreRingTone.NotToday, HLScoreRingTone.Empty)) assertEquals(HLScoreBandPalette.ink, HLScoreBandPalette.arcToken(tone))
        assertEquals(HLScoreBandPalette.fairText, HLScoreBandPalette.textToken(HLScoreBand.fair))
        assertEquals(HLScoreBandPalette.low, HLScoreBandPalette.textToken(HLScoreBand.low))
        assertEquals("only the light amber is darker", HLScoreBandPalette.fair.dark, HLScoreBandPalette.fairText.dark)
    }

    @Test
    fun `the number of a part is readable as text on the card, light and dark`() {
        for (band in HLScoreBand.entries) {
            val token = HLScoreBandPalette.textToken(band)
            assertTrue("$band light", HLContrastClamp.contrastRatio(Color(hex = token.light), Color(hex = 0xFAF8F5)) >= 4.5)
            assertTrue("$band dark", HLContrastClamp.contrastRatio(Color(hex = token.dark), Color(hex = 0x1A1B1F)) >= 4.5)
        }
    }

    @Test
    fun `the value is read with the word under it, and never as nothing`() {
        assertEquals("84, Ready", HLScoreRing.composedAccessibilityValue("84", "Ready", 0.84))
        assertEquals("42", HLScoreRing.composedAccessibilityValue("42", null, 0.42))
        assertTrue(HLScoreRing.composedAccessibilityValue(null, null, 0.6).contains("60"))
    }

    @Test
    fun `the lockup speaks the band after the label, then the detail as a sentence`() {
        fun spoken(tone: HLScoreRingTone, detail: String? = null) = HLScoreRingLockup.spokenLabel("Readiness 84 of 100", tone, isLoad = false, detail)
        assertEquals("Readiness 84 of 100", spoken(HLScoreRingTone.Neutral))
        assertEquals("Readiness 84 of 100", spoken(HLScoreRingTone.Empty, detail = ""))
        val good = spoken(HLScoreRingTone.Band(HLScoreBand.good), "Provisional")
        assertEquals("Readiness 84 of 100, ${HLScoreBand.good.word()}. Provisional", good)
        assertTrue("a heavy load does not read like a low score", HLScoreBand.low.word(isLoad = true) != HLScoreBand.low.word())
    }

    @Test
    fun `the health score brings its own band`() {
        assertEquals(HLScoreRingTone.Neutral, HLScoreRingTone.healthScore(null))
        assertEquals(HealthScoreBand.entries.size, HealthScoreBand.entries.map(HLScoreRingTone::healthScore).distinct().size)
    }

    @Test
    fun `a centre value never reads smaller than the label under the ring`() {
        assertEquals(17.dp, HLScoreRing.centreValueSize(44.dp, 17.dp))
        assertEquals(64f / 3, HLScoreRing.centreValueSize(64.dp, 17.dp).value, 0.001f)
        assertTrue(HLScoreRing.centreValueScaleFloor in 0.4f..0.667f)
    }
}
// WellnessScorePresentation, InsightsScoreCardsBlock: with the score cards of Insights
