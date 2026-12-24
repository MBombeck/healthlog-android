package dev.healthlog.android.screens

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.After

/** A capture with a [HealthRecordWorld] behind it. */
abstract class HealthRecordCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: HealthRecordWorld? = null

    @After
    fun letGo() {
        world?.close()
    }

    /** The page behind [route], after [before] has gone where the picture is taken. */
    protected fun page(
        name: String,
        route: Any,
        world: HealthRecordWorld = HealthRecordWorld(),
        before: ComposeContentTestRule.(HealthRecordWorld) -> Unit,
    ): CapturedScreen {
        this.world = world
        return capture(name, before = { before(world) }) { HealthRecordStack(world, route) }
    }
}

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.waitFor(condition: () -> Boolean) = waitUntil(20_000L) {
    waitForIdle()
    condition()
}

internal fun ComposeContentTestRule.waitForTag(tag: String) = waitFor { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

internal fun ComposeContentTestRule.waitForText(text: String) = waitFor { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

/** Something in the bar or in a menu, which does not scroll. */
internal fun ComposeContentTestRule.press(tag: String) {
    waitForTag(tag)
    onAllNodesWithTag(tag).onFirst().performClick()
    waitForIdle()
}

internal fun ComposeContentTestRule.show(tag: String) {
    waitForTag(tag)
    onAllNodesWithTag(tag).onFirst().performScrollTo()
    waitForIdle()
}

internal fun ComposeContentTestRule.tap(tag: String) {
    show(tag)
    onAllNodesWithTag(tag).onFirst().performClick()
    waitForIdle()
}

internal fun ComposeContentTestRule.scrollToText(text: String) {
    waitForText(text)
    onAllNodesWithText(text, substring = true).onFirst().performScrollTo()
    waitForIdle()
}

internal fun ComposeContentTestRule.tapText(text: String) {
    waitForText(text)
    onAllNodesWithText(text, substring = true).onFirst().performScrollTo().performClick()
    waitForIdle()
}

/** A row that says itself in one sentence. */
internal fun ComposeContentTestRule.tapSpoken(sentence: String) {
    waitFor { onAllNodesWithContentDescription(sentence, substring = true).fetchSemanticsNodes().isNotEmpty() }
    onAllNodesWithContentDescription(sentence, substring = true).onFirst().performScrollTo().performClick()
    waitForIdle()
}

internal fun ComposeContentTestRule.waitForSpoken(sentence: String) =
    waitFor { onAllNodesWithContentDescription(sentence, substring = true).fetchSemanticsNodes().isNotEmpty() }
