package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Going back takes the page it is meant for and no other. */
class NavigationStackTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    /** The `dismiss()` of each page that was shown, by its route. */
    private val dismissals = mutableMapOf<Any, () -> Unit>()

    @Composable
    private fun Page(name: Any, path: SnapshotStateList<Any>) {
        val dismiss = LocalDismiss.current
        SideEffect { dismissals[name] = dismiss }
        HLNavigationPage(onBack = { path.pop() }, title = "$name") { HLPage { Text("Inhalt von $name") } }
    }

    private fun stack(vararg routes: Any, before: ComposeContentTestRule.(SnapshotStateList<Any>) -> Unit): List<Any> {
        assumeTrue(variant == CaptureVariant.germanLight)
        val path = mutableStateListOf<Any>(*routes)
        capture("harness-navigation-stack", before = { before(path) }) {
            NavigationStack(path, root = { Page("Wurzel", path) }, destination = { Page(it, path) })
        }
        return path.toList()
    }

    @Test
    fun `a second tap on back during the way out closes one page`() {
        val left = stack("a", "b") {
            mainClock.autoAdvance = false
            val back = onNodeWithTag("BackButton")
            back.performClick()
            back.performClick()
            mainClock.autoAdvance = true
        }
        assertEquals(listOf<Any>("a"), left)
    }

    @Test
    fun `an answer that comes after the page is gone leaves the next page alone`() {
        val left = stack("a") { path ->
            runOnIdle { path.pop() }
            waitForIdle()
            runOnIdle { path.add("b") }
            waitForIdle()
            runOnIdle { dismissals.getValue("a")() }
        }
        assertEquals(listOf<Any>("b"), left)
    }

    @Test
    fun `the page in front goes`() {
        val left = stack("a", "b") { runOnIdle { dismissals.getValue("b")() } }
        assertEquals(listOf<Any>("a"), left)
    }
}
