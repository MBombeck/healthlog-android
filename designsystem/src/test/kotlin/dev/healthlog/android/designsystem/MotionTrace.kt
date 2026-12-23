package dev.healthlog.android.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue

/** One frame of the test clock, in milliseconds. */
internal const val FRAME = 16L

/** Where a motion is at which moment, computed by SwiftUI (port/vectors/motion.sh). */
internal object SwiftMotion {
    private val json = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "motion.json").readText()).jsonObject
    private val step = json.getValue("stepMilliseconds").jsonPrimitive.int

    val names: Set<String> get() = table("curves").keys

    /** The way from 0 to 1. */
    fun curve(name: String): (Long) -> Double = row("curves", name)

    /** The place of a spring that starts [from] its rest with [speed] per second. */
    fun flight(name: String, from: Double, speed: Double): (Long) -> Double {
        val way = row("curves", name)
        val impulse = row("impulses", name)
        return { from * (1 - way(it)) + speed * impulse(it) }
    }

    private fun table(key: String): JsonObject = json.getValue(key).jsonObject

    private fun row(table: String, name: String): (Long) -> Double {
        val values = table(table).getValue(name).jsonArray.map { it.jsonPrimitive.double }
        return { values[(it / step).toInt().coerceIn(values.indices)] }
    }
}

/** Runs [block] with the clock in its hand: nothing moves but in [record]. */
internal fun ComposeContentTestRule.frameByFrame(block: () -> Unit) {
    waitForIdle()
    mainClock.autoAdvance = false
    try {
        block()
    } finally {
        mainClock.autoAdvance = true
    }
}

/** Shows [frames] pictures and reads something off each. */
internal fun <T> ComposeContentTestRule.record(frames: Int, read: () -> T): List<T> = List(frames) {
    mainClock.advanceTimeByFrame()
    waitForIdle()
    read()
}

internal fun ComposeContentTestRule.touch(tag: String, gesture: TouchInjectionScope.() -> Unit) {
    onNodeWithTag(tag, useUnmergedTree = true).performTouchInput(gesture)
}

/** Moves the finger that is down by [step] dp in each of [frames] frames. A gesture that takes time moves the clock along, so each step takes none. */
internal fun ComposeContentTestRule.drag(tag: String, frames: Int, step: Float) = repeat(frames) {
    touch(tag) { moveBy(Offset(0f, step.dp.toPx()), delayMillis = 0) }
    record(1) {}
}

/** Lifts a finger that has rested, so no speed is left. */
internal fun ComposeContentTestRule.letGoAtRest(tag: String) = touch(tag) {
    advanceEventTime(400)
    up()
}

internal fun ComposeContentTestRule.coordinates(tag: String): LayoutCoordinates =
    onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.coordinates

internal fun ComposeContentTestRule.y(tag: String): Float = coordinates(tag).positionInRoot().y

/** How much larger or smaller an element is drawn than it was laid out. */
internal fun LayoutCoordinates.scale(): Float = (localToRoot(Offset(size.width.toFloat(), 0f)) - localToRoot(Offset.Zero)).x / size.width

/**
 * [seen], one value a frame, keeps to [expected] in every frame, so it neither
 * lags nor stops early with a jump. It may begin up to three frames late.
 * [tolerance] is in the unit of the values.
 */
internal fun assertFollows(seen: List<Float>, atRest: Float, tolerance: Double, expected: (Long) -> Double) {
    val begin = seen.indexOfFirst { abs(it - atRest) > tolerance / 100 } - 1
    assertTrue("nothing moved: $seen", begin >= -1 && seen.any { it != atRest })
    assertTrue("begins ${begin + 1} frames late: $seen", begin <= 2)
    val wrong = seen.withIndex().filter { it.index >= begin }.map { (index, value) ->
        val time = (index - begin) * FRAME
        Triple(time, value, expected(time))
    }.filter { (_, value, wanted) -> abs(value - wanted) > tolerance }
    assertTrue(
        "off the curve in ${wrong.size} of ${seen.size} frames\n" + wrong.take(12).joinToString("\n") { (time, value, wanted) -> "$time ms: $value, Swift $wanted" },
        wrong.isEmpty(),
    )
}
