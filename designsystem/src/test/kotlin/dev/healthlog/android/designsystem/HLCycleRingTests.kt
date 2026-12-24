package dev.healthlog.android.designsystem

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/DesignSystem/HLCycleRingTests.swift, with the suite of its glow. */
class HLCycleRingTests {
    private fun angle(day: Int, length: Int = 28) = HLCycleRing.dayToAngle(day = day, cycleLength = length)

    private fun assertArc(start: Double, end: Double, range: IntRange) {
        val arc = HLCycleRing.dayRangeToArc(range = range, cycleLength = 28)
        assertEquals(start, arc.first, 0.0001)
        assertEquals(end, arc.second, 0.0001)
    }

    @Test
    fun dayOneNearTop() = assertEquals(0.5 / 28.0 * 360.0, angle(1), 0.0001)

    @Test
    fun midCycleOpposite() = assertTrue(angle(14) > 165 && angle(14) < 180)

    @Test
    fun lastDayBelowFullTurn() = assertTrue(angle(28) > 350 && angle(28) < 360)

    @Test
    fun dayClamps() {
        assertEquals(angle(1), angle(0), 0.0)
        assertEquals(angle(28), angle(99), 0.0)
        assertEquals(180.0, angle(1, length = 0), 0.0001)
    }

    @Test
    fun arcs() {
        assertArc(0.0, 1.0, 1..28)
        assertArc(0.0, 5.0 / 28.0, 1..5)
        // The next one begins where this one ends.
        assertArc(5.0 / 28.0, 12.0 / 28.0, 6..12)
        assertArc(24.0 / 28.0, 1.0, 25..99)
        assertArc(9.0 / 28.0, 10.0 / 28.0, 10..10)
    }

    @Test
    fun modelClampsDay() {
        fun model(day: Int) = HLCycleRing.Model(cycleLengthDays = 28, dayOfCycle = day, segments = emptyList(), centerTitle = "", centerSubtitle = "")
        assertEquals(28, model(99).day)
        assertEquals(1, model(0).day)
    }

    @Test
    fun breath() {
        assertEquals(0.5, HLCycleRingGlowMath.breath(0.0), 0.0001)
        for (step in 0..100) assertTrue(HLCycleRingGlowMath.breath(step / 100.0 * 5.5) in 0.0..1.0)
        assertEquals(1.0, HLCycleRingGlowMath.breath(5.5 / 4, period = 5.5), 0.0001)
        assertEquals(0.0, HLCycleRingGlowMath.breath(3 * 5.5 / 4, period = 5.5), 0.0001)
    }

    @Test
    fun lerpBasics() {
        assertEquals(0.16, HLCycleRingGlowMath.lerp(0.16, 0.30, 0.0), 0.0001)
        assertEquals(0.30, HLCycleRingGlowMath.lerp(0.16, 0.30, 1.0), 0.0001)
        assertEquals(0.23, HLCycleRingGlowMath.lerp(0.16, 0.30, 0.5), 0.0001)
    }

    @Test
    fun marker() {
        val (firstX, firstY) = HLCycleRingGlowMath.markerUnitVector(day = 1, cycleLength = 28)
        assertTrue("the first day points up", firstY < 0 && firstX in -0.2..0.2)
        val (middleX, middleY) = HLCycleRingGlowMath.markerUnitVector(day = 14, cycleLength = 28)
        assertTrue("the middle points down", middleY > 0)
        assertEquals(1.0, hypot(middleX, middleY), 0.0001)
    }
}
