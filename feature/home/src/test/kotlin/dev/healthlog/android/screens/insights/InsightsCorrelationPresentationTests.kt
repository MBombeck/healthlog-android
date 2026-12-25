package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DiscoveredCorrelation
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsCorrelationsDiscoveryBlock
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsCorrelationPresentationTests : RuleTest() {
    private fun found(behaviour: String, label: String?, lag: Int = 0, r: Double = 0.41, tier: String = "\"moderate\"") = hlJson.decodeFromString<DiscoveredCorrelation>(
        """{"behaviour":"$behaviour","behaviourLabel":${label?.let { "\"$it\"" }},"outcome":"MOOD","outcomeLabel":"mood","lagDays":$lag,"interpretation":"x",
            "r":$r,"n":41,"pValue":0.01,"qValue":0.02,"tier":$tier}""",
    )

    @Test
    fun `the list opens folded and says so`() {
        assertFalse(InsightsCorrelationsDiscoveryBlock.isInitiallyExpanded)
        assertEquals("Collapsed", InsightsCorrelationsDiscoveryBlock.disclosureAccessibilityValue(isExpanded = false))
        assertEquals("Expanded", InsightsCorrelationsDiscoveryBlock.disclosureAccessibilityValue(isExpanded = true))
    }

    @Test
    fun `a known channel has the words of the app, an unknown one never its raw name`() {
        val known = InsightsCorrelationsDiscoveryBlock.headline(found("TIME_IN_DAYLIGHT", " Environment: Daylight "))
        assertTrue(known, "time in daylight" in known)
        assertFalse(known, "nvironment" in known)
        val unknown = InsightsCorrelationsDiscoveryBlock.headline(found("FUTURE_CUSTOM_SIGNAL", null))
        assertTrue(unknown, "future custom signal" in unknown)
        assertFalse(unknown, "_" in unknown)
    }

    @Test
    fun `it speaks of what goes together, on how many days, and never of a cause`() {
        val next = InsightsCorrelationsDiscoveryBlock.headline(found("SLEEP_DURATION", null, lag = 1, r = -0.41))
        assertTrue(next, next.startsWith("More ") && "tends to go with less" in next && next.endsWith("the next day"))
        val line = InsightsCorrelationsDiscoveryBlock.statLine(found("SLEEP_DURATION", null))
        assertEquals("Based on 41 days · r = 0.41 (moderate)", line)
        assertFalse("(" in InsightsCorrelationsDiscoveryBlock.statLine(found("SLEEP_DURATION", null, tier = "null")))
    }
}
