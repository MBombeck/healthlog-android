package dev.healthlog.android.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Back on a page that holds input. */
class HLDiscardGuardTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var left = 0

    @Test
    fun `back leaves an untouched page at once and asks on one with input`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        var isDirty by mutableStateOf(false)
        drive({ Button(rememberAskingBack(isDirty) { left += 1 }, Modifier.testTag("back")) { Text("Back") } }) {
            onNodeWithTag("back").performClick()
            waitForIdle()
            assertEquals(1, left)
            runOnIdle { isDirty = true }
            onNodeWithTag("back").performClick()
            waitForIdle()
            assertEquals("asked, not left", 1, left)
            onNode(hasText(localized("form.discard.confirm.keep")) and hasClickAction()).performClick()
            waitForIdle()
            assertEquals(1, left)
            onNodeWithTag("back").performClick()
            waitForIdle()
            onNode(hasText(localized("form.discard.confirm.discard")) and hasClickAction()).performClick()
            waitForIdle()
            assertEquals(2, left)
        }
    }

    /** A page without a check mark has nothing to lose, and neither has one whose check mark rests. */
    @Test
    fun `only a check mark that can be tapped is a change`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        var action by mutableStateOf(HLSheetAction.none)
        drive({ Button(rememberAskingBack(action) { left += 1 }, Modifier.testTag("back")) { Text("Back") } }) {
            onNodeWithTag("back").performClick()
            runOnIdle { action = HLSheetAction.save(isEnabled = false) { true } }
            onNodeWithTag("back").performClick()
            waitForIdle()
            assertEquals(2, left)
            runOnIdle { action = HLSheetAction.save { true } }
            onNodeWithTag("back").performClick()
            waitForIdle()
            assertEquals(2, left)
        }
    }
}
