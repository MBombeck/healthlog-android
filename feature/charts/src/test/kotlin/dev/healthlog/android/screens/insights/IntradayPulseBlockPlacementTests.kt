package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.sub.IntradayPulseBlock
import org.junit.Assert.assertEquals
import org.junit.Test

/** The course of the day belongs to the pulse and to no other metric. Its texts are checked with every other one of the app. */
class IntradayPulseBlockPlacementTests {
    @Test
    fun `only the page of the pulse asks for the day`() = assertEquals(listOf(MetricKind.pulse), MetricKind.entries.filter(IntradayPulseBlock::isAvailable))

    @Test
    fun `every part of a day has a name in the answer`() =
        assertEquals(listOf("morning", "afternoon", "evening", "night", "unknown"), IntradayPulseDTO.PartOfDay.entries.map { it.rawValue })
}
