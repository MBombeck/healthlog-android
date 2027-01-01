package dev.healthlog.android.testing.capture

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import dev.healthlog.android.testing.server.answersUnderWay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The answers come on another thread, so the page counts as quiet once none is under way and it has looked the same
 * three times. A tap before that can miss what an answer moves, and a picture shows the page on its way. An answer that
 * does not come within [limit] fails the test by its name.
 */
fun ComposeContentTestRule.settle(limit: Duration = 30.seconds) {
    var last = ""
    var same = 0
    var looks = 0
    val start = TimeSource.Monotonic.markNow()
    while (looks < 100) {
        waitForIdle()
        val open = answersUnderWay()
        val now = look()
        same = if (now == last && open.isEmpty()) same + 1 else 0
        if (same == 2) return
        last = now
        if (open.isEmpty()) looks += 1 else check(start.elapsedNow() < limit) { "still under way after $limit: ${open.joinToString()}" }
        Thread.sleep(20)
    }
}

/**
 * Waits for what the app still does with an answer that is there: on a slow machine the mark that says "loading" stands
 * longer than three looks. One that stays is left to `port/accepted.py`, which refuses it in the picture.
 */
fun ComposeContentTestRule.finishLoading(limit: Duration = 5.seconds) {
    val loads = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate)
    val start = TimeSource.Monotonic.markNow()
    while (onAllNodes(loads, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && start.elapsedNow() < limit) {
        Thread.sleep(20)
        settle()
    }
}

/**
 * Brings [node] into view once the page is quiet. An answer that asks the next question leaves a moment in which none is
 * under way. What comes after it moves the page under the scroll, and then the way is gone once more from the top.
 */
fun ComposeContentTestRule.scrollTo(node: SemanticsNodeInteraction) {
    settle()
    repeat(5) {
        val length = lengths()
        node.performScrollTo()
        val before = look()
        settle()
        if (look() == before && lengths() == length) return
        toTheTop()
        settle()
    }
}

/** Exactly as far as each page stands: a sheet takes what goes beyond its top as the pull that closes it. */
private fun ComposeContentTestRule.toTheTop() {
    val pages = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    for ((index, page) in pages.fetchSemanticsNodes().withIndex()) {
        if (page.config.getOrNull(SemanticsActions.ScrollToIndex) != null) {
            pages[index].performSemanticsAction(SemanticsActions.ScrollToIndex) { it(0) }
        } else {
            val value = page.config[SemanticsProperties.VerticalScrollAxisRange].value()
            if (value > 0) pages[index].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -value) }
        }
    }
}

/** How far each page can be scrolled. A lazy list only guesses it, and its guess changes with the place. */
private fun ComposeContentTestRule.lengths(): List<Float> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes()
        .filter { it.config.getOrNull(SemanticsActions.ScrollToIndex) == null }.map { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() }

/** Everything a person would see change, as one text. */
fun ComposeContentTestRule.look(): String = buildString {
    fun walk(node: SemanticsNode) {
        for (property in shown) append(node.config.getOrNull(property)).append('|')
        append(node.boundsInRoot).append('\n')
        for (child in node.children) walk(child)
    }
    for (root in onAllNodes(isRoot()).fetchSemanticsNodes()) walk(root)
}

private val shown: List<SemanticsPropertyKey<*>> = listOf(
    SemanticsProperties.TestTag, SemanticsProperties.Text, SemanticsProperties.EditableText, SemanticsProperties.ContentDescription,
    SemanticsProperties.StateDescription, SemanticsProperties.ToggleableState, SemanticsProperties.Selected,
)
