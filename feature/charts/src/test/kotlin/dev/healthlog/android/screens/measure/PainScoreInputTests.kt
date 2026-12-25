package dev.healthlog.android.screens.measure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PainScoreInputTests {
    @Test
    fun `the pain is a whole number from 0 to 10`() {
        assertEquals(listOf(0, 0, 0, 3, 10, 10, 10), listOf(-5, -1, 0, 3, 10, 11, 99).map(PainScoreInput::clamp))
        assertEquals(0..10, PainScoreInput.range)
        assertFalse(PainScoreInput.isValid(-1) || PainScoreInput.isValid(11))
        assertTrue(PainScoreInput.isValid(0) && PainScoreInput.isValid(10))
    }
}
