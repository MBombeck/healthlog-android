package dev.healthlog.android.screens.timeline

import androidx.compose.ui.geometry.Offset
import dev.healthlog.android.screens.timeline.TimelineChromeState.Hold
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The controls step aside where the page is low. */
class TimelineChromeTests {
    private fun TimelineChromeState.rested() = restEnded(generation, autoHides = true)

    @Test
    fun `only a low window with a board hides, never with TalkBack or at a large text size`() {
        fun hides(density: TimelineDensity = TimelineDensity.short, board: Boolean = true, assistive: Boolean = false, large: Boolean = false) =
            TimelineChromeState.autoHides(density, showsBoard = board, assistiveTechnology = assistive, accessibilityTextSize = large)
        assertTrue(hides())
        assertFalse(hides(TimelineDensity.regular) || hides(board = false) || hides(assistive = true) || hides(large = true))
    }

    @Test
    fun `after the rest the controls hide, and anything brings them back and starts the rest again`() {
        val hidden = TimelineChromeState().rested()
        assertTrue(hidden.isHidden)
        val back = hidden.interact()
        assertFalse(back.isHidden)
        assertEquals(hidden.generation + 1, back.generation)
        assertFalse("a rest that something overtook hides nothing", back.restEnded(hidden.generation, autoHides = true).isHidden)
        assertFalse(TimelineChromeState().let { it.restEnded(it.generation, autoHides = false) }.isHidden)
        assertEquals(3.5.seconds, TimelineChromeState.restDuration)
    }

    @Test
    fun `what holds the controls keeps them, and the rest begins when it ends`() {
        for (hold in Hold.entries) {
            val held = TimelineChromeState().rested().hold(hold)
            assertFalse(held.isHidden || held.rested().isHidden)
            val released = held.release(hold)
            assertEquals(held.generation + 1, released.generation)
            assertTrue(released.rested().isHidden)
        }
        val two = TimelineChromeState().hold(Hold.touch).hold(Hold.bar)
        assertFalse(two.release(Hold.touch).rested().isHidden)
        assertTrue(two.release(Hold.touch).release(Hold.bar).rested().isHidden)
        assertEquals("releasing what does not hold restarts nothing", TimelineChromeState(), TimelineChromeState().release(Hold.bar))
    }

    @Test
    fun `when the page stops hiding the controls come back`() = assertFalse(TimelineChromeState().rested().autoHidesChanged(false).isHidden)

    @Test
    fun `a touch on the bar keeps it until the next touch on the page`() {
        val menu = TimelineChromeState().touchBegan(onPage = false).touchesEnded()
        assertFalse("an open menu hangs from the bar", menu.rested().isHidden)
        val page = menu.touchBegan(onPage = true)
        assertFalse("a finger rests on the page", page.rested().isHidden)
        assertTrue(page.touchesEnded().rested().isHidden)
    }

    @Test
    fun `only the bar at the top is not the page`() {
        assertTrue(TimelineChromeState.isOnPage(Offset(400f, 200f), barBottom = 44f))
        assertFalse(TimelineChromeState.isOnPage(Offset(800f, 22f), barBottom = 44f))
        assertTrue(TimelineChromeState.isOnPage(Offset(400f, 22f), barBottom = 0f))
    }
}
