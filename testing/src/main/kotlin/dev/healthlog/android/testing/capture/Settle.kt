package dev.healthlog.android.testing.capture

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/** The answers come on another thread, so the page counts as quiet once it has looked the same three times. A tap before that can miss what an answer moves, and a picture shows the page on its way. */
fun ComposeContentTestRule.settle() {
    var last = ""
    var same = 0
    repeat(100) {
        waitForIdle()
        val now = look()
        same = if (now == last) same + 1 else 0
        if (same == 2) return
        last = now
        Thread.sleep(20)
    }
}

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
