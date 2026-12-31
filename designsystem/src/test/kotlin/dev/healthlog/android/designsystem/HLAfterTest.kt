package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** A card that comes late must not push away the row somebody is about to touch. */
class HLAfterTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private enum class Answer { none, card, nothing }

    private var answer by mutableStateOf(Answer.none)

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.englishDark)

    private fun onPage(steps: ComposeContentTestRule.() -> Unit) = drive({
        HLPage {
            if (answer == Answer.card) Box(Modifier.height(200.dp).testTag("card"))
            HLAfter(answer != Answer.none) { Box(Modifier.height(80.dp).testTag("row")) }
        }
    }) {
        mainClock.autoAdvance = false
        steps()
    }

    /** The clock stands still, so nothing else tells the page that the answer is there. */
    private fun ComposeContentTestRule.answers(with: Answer) {
        runOnUiThread {
            answer = with
            Snapshot.sendApplyNotifications()
        }
        mainClock.advanceTimeBy(100)
    }

    private fun ComposeContentTestRule.place(): Float? = onAllNodesWithTag("row").fetchSemanticsNodes().singleOrNull()?.positionInRoot?.y

    @Test
    fun `a row comes with the card above it and then stays`() = onPage {
        mainClock.advanceTimeBy(HLAfter.limit / 2)
        assertEquals("no row to touch yet", null, place())
        answers(Answer.card)
        val shown = checkNotNull(place())
        mainClock.advanceTimeBy(HLAfter.limit * 2)
        assertEquals(shown, place())
    }

    @Test
    fun `no card and a slow answer do not hold the row back`() = onPage {
        mainClock.advanceTimeBy(HLAfter.limit + 100)
        checkNotNull(place())
        answers(Answer.nothing)
        checkNotNull(place())
    }
}
