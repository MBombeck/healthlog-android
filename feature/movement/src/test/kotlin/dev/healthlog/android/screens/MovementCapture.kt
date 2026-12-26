package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import org.junit.After

/** A capture with a [MovementWorld] behind it. */
abstract class MovementCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: MovementWorld? = null

    @After
    fun letGo() {
        world?.close()
    }

    /** The page behind [route], after [before] has gone where the picture is taken. */
    protected fun page(name: String, route: Any, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit): CapturedScreen {
        this.world = world
        return capture(name, before = { before(world) }) { MovementStack(world, route) }
    }

    /** The same for a page that another module leads to. */
    protected fun shown(name: String, world: MovementWorld, content: @Composable () -> Unit, before: ComposeContentTestRule.(MovementWorld) -> Unit): CapturedScreen {
        this.world = world
        return capture(name, before = { before(world) }) { content() }
    }

    /** The same without a picture: [steps] go through the page and look at what the server was asked. */
    protected fun walk(route: Any, world: MovementWorld = MovementWorld(), steps: ComposeContentTestRule.(MovementWorld) -> Unit) {
        this.world = world
        drive({ MovementStack(world, route) }) { steps(world) }
    }
}

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.waitFor(condition: () -> Boolean) = waitUntil(20_000L) {
    waitForIdle()
    condition()
}

internal fun ComposeContentTestRule.waitForTag(tag: String) = waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

/** Something in the bar, in a menu or in a sheet, which does not scroll. */
internal fun ComposeContentTestRule.press(tag: String) {
    waitForTag(tag)
    settle()
    onAllNodesWithTag(tag).onFirst().performClick()
    waitForIdle()
}

/** Goes to a part of the page, also to one that a lazy list has not built yet. */
internal fun ComposeContentTestRule.show(tag: String) {
    waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() || goTo(tag) }
    settle()
    onAllNodesWithTag(tag).onFirst().performScrollTo()
    waitForIdle()
}

private fun ComposeContentTestRule.goTo(tag: String): Boolean {
    val lists = onAllNodes(hasScrollToNodeAction())
    if (lists.fetchSemanticsNodes().isEmpty()) return false
    return runCatching { lists.onFirst().performScrollToNode(hasTestTag(tag)) }.isSuccess
}

internal fun ComposeContentTestRule.tap(tag: String) {
    show(tag)
    onAllNodesWithTag(tag).onFirst().performClick()
    waitForIdle()
}

internal fun ComposeContentTestRule.showText(text: String) {
    waitFor { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    settle()
    onAllNodesWithText(text, substring = true).onFirst().performScrollTo()
    waitForIdle()
}
