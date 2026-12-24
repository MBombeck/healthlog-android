package dev.healthlog.android.designsystem

import dev.healthlog.android.designsystem.HLSwipeToDismiss.Axis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HLSwipeToDismissContractTests {
    private fun dismisses(offset: Float, predictedEnd: Float) = HLSwipeToDismiss.dismisses(offset, predictedEnd, width = 360f)

    @Test
    fun `only a clearly sideways drag locks, a short one decides nothing yet`() {
        assertNull(HLSwipeToDismiss.axis(12f, 2f))
        assertEquals(
            listOf(Axis.horizontal, Axis.horizontal, Axis.vertical, Axis.vertical),
            listOf(30f to 4f, -30f to 10f, 20f to 15f, 2f to -40f).map { (x, y) -> HLSwipeToDismiss.axis(x, y) },
        )
    }

    @Test
    fun `past half the width either way, letting go puts the card away`() {
        assertTrue(dismisses(190f, 190f))
        assertTrue(dismisses(-190f, -190f))
        assertFalse(dismisses(150f, 170f))
    }

    @Test
    fun `a firm flick puts it away early, not one back toward the start and not a nudge`() {
        assertTrue(dismisses(100f, 600f))
        for ((offset, end) in listOf(100f to -600f, 0f to 600f, 40f to 700f, 60f to 420f)) assertFalse("$offset $end", dismisses(offset, end))
    }

    @Test
    fun `the card follows with weight, the haptic and the full symbol come at the threshold`() {
        assertEquals(listOf(85f, -85f), listOf(100f, -100f).map(HLSwipeToDismiss::resistedOffset))
        assertEquals(listOf(false, true), listOf(179f, 180f).map { HLSwipeToDismiss.isPastThreshold(it, 360f) })
        assertEquals(listOf(0.5f, 1f, 0f), listOf(HLSwipeToDismiss.symbolOpacity(90f, 360f), HLSwipeToDismiss.symbolOpacity(-300f, 360f), HLSwipeToDismiss.symbolOpacity(10f, 0f)))
    }
}
