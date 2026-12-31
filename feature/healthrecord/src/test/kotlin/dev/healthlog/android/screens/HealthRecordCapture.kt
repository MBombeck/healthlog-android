package dev.healthlog.android.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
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

    /** The same without a picture, for a walk that ends somewhere a capture stands already. */
    protected fun walk(route: Any, world: HealthRecordWorld, steps: ComposeContentTestRule.(HealthRecordWorld) -> Unit) {
        this.world = world
        drive({ HealthRecordStack(world, route) }) { steps(world) }
    }

    /**
     * The same in a tab. [before] gets a function that puts another tab in front and comes back. Such a run tests what
     * stays; its picture is that of the page.
     */
    protected fun tab(
        name: String,
        route: Any,
        world: HealthRecordWorld = HealthRecordWorld(),
        before: ComposeContentTestRule.(world: HealthRecordWorld, leaveAndReturn: () -> Unit) -> Unit,
    ): CapturedScreen {
        this.world = world
        var isInFront by mutableStateOf(true)
        return capture(
            name,
            before = {
                before(world) {
                    runOnIdle { isInFront = false }
                    waitForIdle()
                    runOnIdle { isInFront = true }
                    waitForIdle()
                }
            },
        ) { HealthRecordTab(world, route, isInFront) }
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
    settle()
    onAllNodesWithTag(tag).onFirst().performClick()
    waitForIdle()
}

/** Until it stands there: an answer that comes after [settle] pushes the row out again. */
internal fun ComposeContentTestRule.show(tag: String) {
    waitForTag(tag)
    waitFor {
        settle()
        val row = onAllNodesWithTag(tag).onFirst()
        row.performScrollTo()
        settle()
        row.isDisplayed()
    }
}

/** With a finger, on the place where it stands: for a page whose answers have all come. Each page has one of these. */
internal fun ComposeContentTestRule.touch(tag: String) {
    show(tag)
    onAllNodesWithTag(tag).onFirst().assertIsDisplayed().assertIsEnabled().performClick()
    waitForIdle()
}

/** On the row itself, not on the place where it stood: an answer that comes after [settle] moves it away from under the finger. */
internal fun ComposeContentTestRule.tap(tag: String) {
    show(tag)
    val row = onAllNodesWithTag(tag).onFirst()
    // The action itself would also work below another page or on a button that is off.
    row.assertIsDisplayed().assertIsEnabled()
    if (SemanticsActions.OnClick in row.fetchSemanticsNode().config) row.performSemanticsAction(SemanticsActions.OnClick) else row.performClick()
    waitForIdle()
}

/** As [show]. */
internal fun ComposeContentTestRule.scrollToText(text: String) {
    waitForText(text)
    waitFor {
        settle()
        val row = onAllNodesWithText(text, substring = true).onFirst()
        row.performScrollTo()
        settle()
        row.isDisplayed()
    }
}

/** A page that no row of the record leads to. */
internal fun ComposeContentTestRule.push(world: HealthRecordWorld, page: PushedPage) {
    waitForIdle()
    runOnIdle { world.container.appRouter.morePath.add(page) }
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

/** An answer of a menu or of a list. */
internal fun ComposeContentTestRule.tapText(text: String) {
    waitForText(text)
    settle()
    onAllNodesWithText(text).onFirst().performScrollTo().performClick()
    waitForIdle()
}
