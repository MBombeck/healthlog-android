package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodStability
import dev.healthlog.android.screens.WellbeingTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/MoodStabilityCopyTests.swift. */
class MoodStabilityCopyTests : WellbeingTest() {
    @Test
    fun bandCopyPresent() {
        for (band in MoodStability.Band.entries) {
            val label = MoodStabilitySection.bandLabel(band)
            assertTrue(band.rawValue, label.isNotEmpty() && !label.startsWith("mood."))
            val caption = MoodStabilitySection.caption(MoodStability(score = 60, stdDev = 0.8, band = band, days = 30))
            assertTrue(caption, label in caption && "30" in caption)
        }
    }

    @Test
    fun bandCopyDistinct() = assertEquals(MoodStability.Band.entries.size, MoodStability.Band.entries.map(MoodStabilitySection::bandLabel).toSet().size)

    @Test
    fun flaggingThreshold() = assertEquals(listOf(MoodStability.Band.veryVariable), MoodStability.Band.entries.filter { it.isFlagged })
}
