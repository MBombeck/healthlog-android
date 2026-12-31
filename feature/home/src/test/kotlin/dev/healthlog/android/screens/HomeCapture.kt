package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import org.junit.After

/** A capture with a [HomeWorld] behind it. */
abstract class HomeCapture(variant: CaptureVariant, size: IntSize = IntSize(CaptureVariant.WIDTH, CaptureVariant.HEIGHT)) : ScreenCapture(variant, size = size) {
    private var world: HomeWorld? = null

    @After
    fun letGo() {
        world?.close()
    }

    protected fun screen(
        name: String,
        world: HomeWorld = HomeWorld(),
        content: @Composable (HomeWorld) -> Unit,
        before: ComposeContentTestRule.(HomeWorld) -> Unit,
    ) {
        this.world = world
        capture(name, before = { before(world) }) { content(world) }
    }
}

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.waitFor(condition: () -> Boolean) = waitUntil(30_000L) {
    waitForIdle()
    condition()
}

internal fun ComposeContentTestRule.waitForTag(tag: String) = try {
    waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
} catch (late: ComposeTimeoutException) {
    val here = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag)).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
    throw AssertionError("no $tag, but $here", late)
}

internal fun ComposeContentTestRule.waitForText(text: String) = waitFor { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

internal fun ComposeContentTestRule.tap(tag: String) {
    waitForTag(tag)
    settle()
    onNodeWithTag(tag).performScrollTo().performClick()
    waitForIdle()
}
