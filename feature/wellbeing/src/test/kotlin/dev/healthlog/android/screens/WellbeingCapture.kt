package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import org.junit.After

/** A capture with a [WellbeingWorld] behind it. */
abstract class WellbeingCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: WellbeingWorld? = null

    @After
    fun letGo() {
        world?.close()
    }

    protected fun screen(
        name: String,
        world: WellbeingWorld = WellbeingWorld(),
        content: @Composable (WellbeingWorld) -> Unit,
        before: ComposeContentTestRule.(WellbeingWorld) -> Unit,
    ) {
        this.world = world
        capture(name, before = { before(world) }) { content(world) }
    }
}

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.waitFor(condition: () -> Boolean) = waitUntil(10_000L) {
    waitForIdle()
    condition()
}

internal fun ComposeContentTestRule.waitForTag(tag: String) = waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

internal fun ComposeContentTestRule.waitForText(text: String) = waitFor { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

internal fun ComposeContentTestRule.tap(tag: String) {
    waitForTag(tag)
    settle()
    onNodeWithTag(tag).performScrollTo().performClick()
    waitForIdle()
}
