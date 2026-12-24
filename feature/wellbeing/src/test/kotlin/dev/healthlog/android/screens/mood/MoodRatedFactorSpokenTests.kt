package dev.healthlog.android.screens.mood

import org.junit.Assert.assertEquals
import org.junit.Test

/** A screen reader moves a slider by the steps it announces, and by a twentieth where it announces none. */
class MoodRatedFactorSpokenTests {
    @Test
    fun `of two states one move reaches the other`() {
        assertEquals(1.0, MoodRatedFactorRow.spokenPosition(0.05, from = 0.0, twoState = true), 0.0)
        assertEquals(0.0, MoodRatedFactorRow.spokenPosition(0.95, from = 1.0, twoState = true), 0.0)
        // Not rated yet it stands in the middle.
        assertEquals(1.0, MoodRatedFactorRow.spokenPosition(0.55, from = 0.5, twoState = true), 0.0)
    }

    @Test
    fun `with more states the place asked for counts`() = assertEquals(0.75, MoodRatedFactorRow.spokenPosition(0.75, from = 0.5, twoState = false), 0.0)
}
