package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.screens.insights.SleepNightFixture.segment
import dev.healthlog.android.screens.insights.SleepNightFixture.session
import dev.healthlog.android.screens.insights.sub.SleepHypnogramLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which stretches of a night have a place in time. */
class SleepHypnogramLayoutTests {
    @Test
    fun `totals that all end on waking are no course`() {
        assertTrue(
            SleepHypnogramLayout.isSummaryShaped(
                listOf(segment(SleepStage.awake, 450, 480), segment(SleepStage.core, 220, 480), segment(SleepStage.rem, 390, 480), segment(SleepStage.deep, 400, 480)),
            ),
        )
        assertFalse(SleepHypnogramLayout.isSummaryShaped(listOf(segment(SleepStage.core, 0, 90), segment(SleepStage.deep, 90, 150), segment(SleepStage.rem, 150, 200))))
        assertFalse("one stretch says nothing", SleepHypnogramLayout.isSummaryShaped(listOf(segment(SleepStage.asleep, 0, 445))))
    }

    @Test
    fun `a stretch ends where the night does, and the time in bed is not one`() {
        val placed = SleepHypnogramLayout.positionedSegments(SleepNightFixture.overlapping)
        assertEquals(setOf(SleepStage.core, SleepStage.deep), placed.map { it.stage }.toSet())
        assertEquals(SleepNightFixture.overlapping.start, placed.first { it.stage == SleepStage.core }.start)
        assertEquals(SleepNightFixture.overlapping.end, placed.first { it.stage == SleepStage.deep }.end)
    }

    @Test
    fun `the shares stand from deep to awake and make a whole`() {
        val shares = SleepHypnogramLayout.distribution(
            session(stages = mapOf(SleepStage.deep to 60, SleepStage.core to 240, SleepStage.rem to 90, SleepStage.awake to 10, SleepStage.inBed to 480)),
        )
        assertEquals(listOf(SleepStage.deep, SleepStage.core, SleepStage.rem, SleepStage.awake), shares.map { it.stage })
        assertEquals(1f, shares.sumOf { it.fraction.toDouble() }.toFloat(), 0.0001f)
        assertTrue(SleepHypnogramLayout.distribution(session()).isEmpty())
    }
}
