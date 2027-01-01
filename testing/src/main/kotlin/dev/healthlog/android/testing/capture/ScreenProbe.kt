package dev.healthlog.android.testing.capture

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import org.robolectric.Shadows.shadowOf

/** What one control did. [effect] is "none" when nobody could tell that it was touched. */
@Serializable
internal data class Touch(val what: String, val role: String, val effect: String, val restless: Map<String, Int> = emptyMap())

/**
 * How a screen answers a finger. Written as `probe/touch.json` beside its
 * captures; `port/probes.py` judges it, so an exception needs a reason in one
 * list and not in the test.
 *
 * @param scroll the composables that ran in at least half of the [frames] of one slow drag, with the number of frames; null when nothing scrolls
 * @param stopped why the controls after the last of [touches] were not tried
 */
@Serializable
internal data class ScreenProbe(val name: String, val frames: Int, val scroll: Map<String, Int>?, val touches: List<Touch>, val stopped: String?)

/**
 * Drags the page once, then touches every control on it that no capture before
 * has touched. The screen is shown anew for each, so one does not hide the next.
 *
 * @param showAgain composes the screen from its beginning and walks to the state of the capture
 * @param opened how many addresses the screen has opened in the browser so far
 */
internal class ScreenProber(
    private val compose: ComposeContentTestRule,
    private val activity: ComponentActivity,
    private val density: Float,
    private val showAgain: () -> Unit,
    private val opened: () -> Int,
) {
    private data class Control(val name: String, val role: String)

    private val counter = RecompositionCounter()
    private val clickable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
    private val started = System.nanoTime()

    fun run(name: String): ScreenProbe {
        // A test of a motion may have stopped the clock.
        compose.mainClock.autoAdvance = true
        liftFinger()
        val scroll = scroll()
        val touches = mutableListOf<Touch>()
        var stopped: String? = null
        val controls = controls().map(::control)
        for ((index, control) in controls.withIndex()) {
            if (!tried.add("${control.role} ${control.name.replace(Regex("\\d+"), "0")}")) continue
            if (TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) > BUDGET_SECONDS) {
                stopped = "the time for one screen is over"
                break
            }
            val again = runCatching(::startOver).exceptionOrNull()
            if (again != null) {
                stopped = "the screen did not come back: ${again.toString().lineSequence().first()}"
                break
            }
            val node = find(control, index)
            var touch = if (node == null) Touch(control.name, control.role, "gone") else touch(node, control)
            if (touch.restless.isNotEmpty()) {
                // The answers of a page that opens compose its words too, each in a frame of its own. A motion does so every time.
                val second = runCatching { startOver(); find(control, index)?.let { touch(it, control) } }.getOrNull()
                if (second != null) touch = touch.copy(restless = touch.restless.filterKeys { it in second.restless })
            }
            touches += touch
        }
        return ScreenProbe(name, FRAMES, scroll, touches, stopped)
    }

    private fun startOver() {
        liftFinger()
        leaveSubpages()
        showAgain()
        liftFinger()
    }

    private fun find(control: Control, index: Int): SemanticsNode? =
        controls().let { here -> here.getOrNull(index)?.takeIf { control(it) == control } ?: here.firstOrNull { control(it) == control } }

    private fun controls(): List<SemanticsNode> = compose.onAllNodes(clickable).fetchSemanticsNodes(atLeastOneRootRequired = false).filter { node ->
        // A field takes words, and what is chosen already does not have to answer.
        SemanticsActions.SetText !in node.config && SemanticsProperties.Disabled !in node.config && node.config.getOrNull(SemanticsProperties.Selected) != true
    }

    private fun control(node: SemanticsNode): Control {
        val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
        val written = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
        val name = node.config.getOrNull(SemanticsProperties.TestTag) ?: spoken.ifEmpty { written }
        return Control(name, node.config.getOrNull(SemanticsProperties.Role)?.toString() ?: "button")
    }

    private fun touch(node: SemanticsNode, control: Control): Touch {
        val action = node.config[SemanticsActions.OnClick].action ?: return Touch(control.name, control.role, "none")
        val before = trace()
        val failures = mutableListOf<Throwable>()
        val runs = counter.during(compose.mainClock) {
            runCatching {
                compose.runOnUiThread { action() }
                compose.waitForIdle()
            }.onFailure { failures += it }
        }
        var after = trace()
        // An answer that comes over another thread is not there at once.
        repeat(LATE_LOOKS) {
            if (failures.isNotEmpty() || runs.isNotEmpty() || after != before) return@repeat
            Thread.sleep(50)
            compose.waitForIdle()
            after = trace()
        }
        val effect = when {
            failures.isNotEmpty() -> "failed: ${failures[0].toString().lineSequence().first()}"
            after.addresses != before.addresses -> "address"
            after.activity != before.activity -> "activity"
            after.clip != before.clip -> "clipboard"
            after.found != before.found || after.written != before.written -> "screen"
            // A request that ends where it began: something ran all the same.
            runs.isNotEmpty() -> "state"
            else -> "none"
        }
        return Touch(control.name, control.role, effect, runs.filterValues { it >= FRAMES / 2 })
    }

    /** Everything a touch can change that a person or another app sees. */
    private data class Trace(val found: List<CapturedElement>, val written: List<CapturedText>, val addresses: Int, val activity: String?, val clip: String?)

    private fun trace() = Trace(
        found = elements(roots(merged = true), density),
        written = texts(roots(merged = false), density),
        addresses = opened(),
        activity = shadowOf(activity).peekNextStartedActivity()?.toString(),
        clip = (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.toString(),
    )

    private fun roots(merged: Boolean): List<SemanticsNode> =
        compose.onAllNodes(isRoot(), useUnmergedTree = !merged).fetchSemanticsNodes(atLeastOneRootRequired = false)

    /** The capture may show a page under a finger that is still down. */
    private fun liftFinger() {
        compose.onAllNodes(isRoot())[0].performTouchInput { if (currentPosition() != null) cancel() }
        compose.waitForIdle()
    }

    /** What an earlier touch pushed or opened is still there when the stores of the test hold it. */
    private fun leaveSubpages() {
        val back = activity.onBackPressedDispatcher
        repeat(4) {
            if (!back.hasEnabledCallbacks()) return
            compose.runOnUiThread { back.onBackPressed() }
            compose.waitForIdle()
        }
    }

    private fun scroll(): Map<String, Int>? {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val pages = compose.onAllNodes(scrollable, useUnmergedTree = true)
        val index = pages.fetchSemanticsNodes(atLeastOneRootRequired = false).indexOfFirst {
            it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f && it.size.height > 200 * density
        }
        if (index < 0) return null
        val runs = counter.during(compose.mainClock) {
            pages[index].performTouchInput {
                // In the margin of the page, beside the cards.
                down(Offset(5.dp.toPx(), height * 0.7f))
                repeat(FRAMES) { moveBy(Offset(0f, -6.dp.toPx())) }
                up()
            }
        }
        return runs.filterValues { it >= FRAMES / 2 }
    }

    private companion object {
        const val FRAMES = 20
        const val LATE_LOOKS = 10
        const val BUDGET_SECONDS = 90L

        /** A button is the same on every page, and one touch says what it does. */
        val tried = mutableSetOf<String>()
    }
}
