package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsHealthStatusCard
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line of a shift in the card of the health status. */
class InsightsHealthStatusCardTests : RuleTest() {
    private val shift = hlJson.decodeFromString<InsightsHealthStatusDTO>(
        """{"present":true,"deviations":[],"shifts":[{"metric":"PULSE","breakDate":"2025-12-04","beforeMean":61,"afterMean":68,"direction":"up"}]}""",
    ).shifts.single()

    @Test
    fun `the day has its year and the form the person chose`() {
        assertTrue(InsightsHealthStatusCard.shiftSubline(shift), "Dec 4, 2025" in InsightsHealthStatusCard.shiftSubline(shift))
        UserDefaults.standard.set("DMY", forKey = HLDateFormat.defaultsKey)
        assertTrue(InsightsHealthStatusCard.shiftSubline(shift), "4 Dec 2025" in InsightsHealthStatusCard.shiftSubline(shift))
    }
}
