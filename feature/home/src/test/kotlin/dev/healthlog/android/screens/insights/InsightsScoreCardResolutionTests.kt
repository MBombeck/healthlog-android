package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.hasExplicitScoreRingSelection
import dev.healthlog.android.models.resolvedScoreRingSelection
import dev.healthlog.android.screens.insights.sub.InsightsScoreCardResolution
import dev.healthlog.android.screens.insights.sub.InsightsScoreCardsBlock
import dev.healthlog.android.screens.insights.sub.InsightsScoreHead
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the cases of `HeroRingsInsightsTests`: an account nobody touched looks the same on every server. */
class InsightsScoreCardResolutionTests {
    private val all = InsightsScoreCardsBlock.hideableCardOrder

    private fun cards(selection: List<ScoreRingID>?, vararg hidden: String) = InsightsScoreCardResolution.visibleOrderedIDs(all, selection, hidden.toSet())

    @Test
    fun `only the recovery follows the rings somebody chose`() {
        assertEquals(listOf("RECOVERY_SCORE"), InsightsScoreCardResolution.selectionGovernedIDs(all).toList())
        assertEquals(setOf("RECOVERY_SCORE", "STRAIN_SCORE", "STRESS_SCORE", "FITNESS_AGE", "VASCULAR_AGE_DELTA", "HRV_BALANCE"), all.toSet())
    }

    @Test
    fun `without a choice the hidden ones of this phone count`() {
        assertEquals(all, cards(null))
        assertEquals(all - setOf("RECOVERY_SCORE", "FITNESS_AGE"), cards(null, "RECOVERY_SCORE", "FITNESS_AGE"))
    }

    @Test
    fun `a choice shows its rings first, and nothing that has no card`() {
        assertEquals(listOf("RECOVERY_SCORE", "FITNESS_AGE", "VASCULAR_AGE_DELTA", "HRV_BALANCE", "STRESS_SCORE", "STRAIN_SCORE"), cards(listOf(ScoreRingID.sleepScore, ScoreRingID.recovery)))
        assertFalse("RECOVERY_SCORE" in cards(listOf(ScoreRingID.readiness)))
        assertEquals("the choice wins", "RECOVERY_SCORE", cards(listOf(ScoreRingID.recovery), "RECOVERY_SCORE").first())
        assertFalse("HRV_BALANCE" in cards(listOf(ScoreRingID.readiness), "HRV_BALANCE"))
        val every = cards(ScoreRingID.entries)
        assertTrue(all.containsAll(every))
        assertEquals(every.size, every.toSet().size)
    }

    /** The scores at the head and the cards below, as a layout of the server makes them. */
    private fun page(rings: String, order: String): List<List<String>> {
        val layout = hlJson.decodeFromString<DashboardWidgetLayout>("""{"version":1,"widgets":[],"selectedScoreRings":[$rings],"heroRingOrder":[$order]}""")
        assertTrue(layout.hasExplicitScoreRingSelection)
        val selection = layout.resolvedScoreRingSelection
        return listOf(InsightsScoreHead.optionalScores(selection, hidden = emptySet()), cards(selection))
    }

    @Test
    fun `an untouched account sees the same cards on the server before and today`() {
        val before = page(""""MED_COMPLIANCE"""", """"HEALTH_SCORE","MED_COMPLIANCE"""")
        assertEquals(before, page(""""SLEEP_SCORE","READINESS"""", """"HEALTH_SCORE","SLEEP_SCORE","READINESS""""))
        assertEquals(listOf("STRESS_SCORE", "STRAIN_SCORE"), before.first())
        assertEquals("RECOVERY_SCORE", page(""""RECOVERY_SCORE"""", """"HEALTH_SCORE","RECOVERY_SCORE"""").first().first())
    }
}
