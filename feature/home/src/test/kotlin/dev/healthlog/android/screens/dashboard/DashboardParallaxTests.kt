package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.HLMotion
import org.junit.Assert.assertEquals
import org.junit.Test

/** The greeting fades while the page moves under it. */
class DashboardParallaxTests {
    private fun opacity(offset: Float, reduceMotion: Boolean = false) = DashboardParallaxMath.greetingOpacity(offset, reduceMotion)

    @Test
    fun `it fades evenly to its floor and no further`() {
        val distance = HLMotion.parallaxFadeDistance
        val floor = HLMotion.parallaxFadeFloor
        assertEquals(1f, opacity(0f), 0f)
        assertEquals("pulled down", 1f, opacity(-40f), 0f)
        assertEquals(1f - (1f - floor) / 2, opacity(distance / 2), 0.0001f)
        assertEquals(floor, opacity(distance), 0.0001f)
        assertEquals(floor, opacity(distance * 4), 0.0001f)
    }

    @Test
    fun `with animations turned off it stays`() = assertEquals(1f, opacity(HLMotion.parallaxFadeDistance * 2, reduceMotion = true), 0f)
}
