package dev.healthlog.android.screens.mood

import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.util.HLClock
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/MoodHeatmapPaletteTests.swift. */
class MoodHeatmapPaletteTests : WellbeingTest() {
    @Test
    fun bucketMapping() {
        assertEquals(listOf(1, 1, 2, 2, 3, 5, 5), listOf(1.0, 1.4, 1.5, 2.4, 3.0, 4.5, 5.0).map(MoodHeatmapPalette::bucket))
        assertNull(MoodHeatmapPalette.bucket(forAvg = 0.0))
        assertNull(MoodHeatmapPalette.bucket(forAvg = -1.0))
        assertEquals(5, MoodHeatmapPalette.bucket(forAvg = 6.0))
        assertEquals(1, MoodHeatmapPalette.bucket(forAvg = 0.4))
    }

    /** Before two weeks the calendar would be almost empty. */
    @Test
    fun historyGate() {
        val now = HLClock.now()
        fun shown(daysAgo: Long) = MoodHeatmapSection.hasEnoughHistory(listOf(now.minus(Duration.ofDays(daysAgo))), now = now)
        assertFalse(shown(13))
        assertTrue(shown(14))
        assertTrue(shown(30))
        assertFalse(MoodHeatmapSection.hasEnoughHistory(emptyList(), now = now))
    }
}
