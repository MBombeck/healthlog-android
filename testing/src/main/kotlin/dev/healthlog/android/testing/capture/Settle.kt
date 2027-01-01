package dev.healthlog.android.testing.capture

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
        val pages = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy))
        for (index in pages.fetchSemanticsNodes().indices) pages[index].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -FAR) }
        settle()
    }
}

/** How far each page can be scrolled. A lazy list only guesses it, and its guess changes with the place. */
private fun ComposeContentTestRule.lengths(): List<Float> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes()
        .filter { it.config.getOrNull(SemanticsActions.ScrollToIndex) == null }.map { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() }

private const val FAR = 100_000f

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
