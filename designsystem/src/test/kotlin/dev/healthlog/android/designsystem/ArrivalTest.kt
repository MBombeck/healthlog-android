package dev.healthlog.android.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What takes the place of something else, picture by picture: digits that roll, and content that was waited for. */
class ArrivalTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var view: View
    private var number by mutableStateOf("71,4")
    private var phase by mutableStateOf<HLLoadPhase>(HLLoadPhase.Loading)

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    private fun picture(): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun Bitmap.part(of: Rect): Bitmap = Bitmap.createBitmap(this, of.left.toInt(), of.top.toInt(), of.width.toInt(), of.height.toInt())

    /** Skia dithers a gradient by the place it lies at. */
    private fun Bitmap.looksLike(other: Bitmap) = (0 until width step 7).all { x ->
        abs(android.graphics.Color.red(getPixel(x, height / 2)) - android.graphics.Color.red(other.getPixel(x, height / 2))) <= 2
    }

    private fun ComposeContentTestRule.bounds(tag: String): Rect = coordinates(tag).boundsInRoot()

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        view = LocalView.current
        Column(Modifier.fillMaxSize().background(HLSurface.primary).padding(24.dp), Arrangement.spacedBy(12.dp)) { content() }
    }

    @Test
    fun `only the digit that differs moves`() {
        capture("motion-digits", before = {
            val place = bounds("number")
            val rest = picture().part(place)
            frameByFrame {
                runOnUiThread { number = "71,9" }
                val seen = record(30) { picture().part(place) }
                // Two of the four characters lie well inside the left 40 %.
                val still = (place.width * 0.4f).toInt()
                fun Bitmap.left() = Bitmap.createBitmap(this, 0, 0, still, height)
                assertTrue("the digits that stay stand still", seen.all { it.left().sameAs(rest.left()) })
                val pictures = seen.filterNot { it.sameAs(rest) || it.sameAs(seen.last()) }
                assertTrue("the last one is on its way in ${pictures.size} pictures", pictures.size >= 5)
            }
        }) { Page { HlNumericChange(number, Modifier.testTag("number")) { Text(it, font = Font.hlMetric(60.dp).monospacedDigit(), lineLimit = 1) } } }
    }

    @Test
    fun `a number that gets another digit rolls as a whole and stands where it belongs`() {
        capture("motion-digits-more", before = {
            runOnUiThread { number = "99" }
            waitForIdle()
            runOnUiThread { number = "100" }
            waitForIdle()
            val rolled = picture().part(bounds("number"))
            assertTrue("it looks like a number that was never another", rolled.sameAs(picture().part(bounds("fresh"))))
        }) {
            Page {
                HlNumericChange(number, Modifier.testTag("number")) { Text(it, font = Font.hlMetric(60.dp).monospacedDigit(), lineLimit = 1) }
                Text("100", Modifier.testTag("fresh"), Font.hlMetric(60.dp).monospacedDigit(), lineLimit = 1)
            }
        }
    }

    @Composable
    private fun Waiting() = HLStateContainer(phase, skeleton = { HLCard { HLSkeleton(height = 60.dp) } }, empty = {}) {
        HLCard(modifier = Modifier.testTag("card")) { Text("Inhalt", Modifier.testTag("words"), Font.hlMetric(60.dp)) }
        HLCard { Text("Zweite", HLTextRole.rowTitle) }
    }

    @Test
    fun `what was waited for comes up in its card, whose surface stays`() {
        capture("motion-arrival", before = {
            frameByFrame {
                runOnUiThread { phase = HLLoadPhase.Loaded }
                while (onAllNodesWithTag("card").fetchSemanticsNodes().isEmpty()) record(1) {}
                val seen = record(20) { picture().part(bounds("card")) }
                fun Bitmap.darkest() = (0 until width step 3).minOf { x -> (0 until height step 3).minOf { y -> android.graphics.Color.red(getPixel(x, y)) } }
                val ink = seen.map { it.darkest() }
                assertTrue("the words come up softly: $ink", ink.first() > ink.last() + 60 && ink.distinct().size >= 5)
                assertTrue("and get darker only: $ink", ink.zipWithNext().all { (a, b) -> b <= a + 1 })
                val corner = seen.map { it.getPixel(it.width / 2, 12) }
                assertEquals("the surface of the card stands from the first picture on", 1, corner.distinct().size)
            }
        }) { Page { Waiting() } }
    }

    @Test
    fun `what was there from the beginning does not come up`() {
        phase = HLLoadPhase.Loaded
        capture("motion-arrival-none", before = {
            frameByFrame {
                val seen = record(6) { picture() }
                assertTrue(seen.all { it.sameAs(seen.first()) })
            }
        }) { Page { Waiting() } }
    }

    @Test
    fun `one light passes over all skeletons, whenever they appeared`() {
        // While the clock runs by itself, the test ends every animation that would never end.
        var shown by mutableStateOf(0)
        capture("motion-skeletons", before = {
            frameByFrame {
                runOnUiThread { shown = 1 }
                record(17) {}
                runOnUiThread { shown = 2 }
                record(3) {}
                val alike = record(20) { picture().let { it.part(bounds("one")).looksLike(it.part(bounds("two"))) } }
                assertTrue("$alike", alike.all { it })
                val one = picture().part(bounds("one"))
                record(10) {}
                assertFalse("it moves", one.looksLike(picture().part(bounds("one"))))
            }
        }) {
            Page {
                Row(Modifier.testTag("one")) { if (shown > 0) HLSkeleton(height = 40.dp) }
                Row(Modifier.fillMaxWidth().testTag("two")) { if (shown > 1) HLSkeleton(height = 40.dp) }
            }
        }
    }

    @Test
    fun `a line and a ring are drawn once, and stand there when somebody comes back`() {
        var isShown by mutableStateOf(false)
        capture("motion-drawn", before = {
            fun ink(tag: String) = picture().part(bounds(tag)).let { part -> (0 until part.width step 4).sumOf { x -> (0 until part.height step 4).count { y -> android.graphics.Color.red(part.getPixel(x, y)) < 140 } } }
            frameByFrame {
                runOnUiThread { isShown = true }
                while (onAllNodesWithTag("line").fetchSemanticsNodes().isEmpty()) record(1) {}
                val seen = record(45) { ink("line") to ink("ring") }
                for (inks in listOf(seen.map { it.first }, seen.map { it.second })) {
                    assertTrue("it grows: $inks", inks.first() < inks.last() / 3 && inks.zipWithNext().all { (a, b) -> b >= a - 1 } && inks.distinct().size > 6)
                }
                runOnUiThread { isShown = false }
                record(3) {}
                runOnUiThread { isShown = true }
                while (onAllNodesWithTag("line").fetchSemanticsNodes().isEmpty()) record(1) {}
                assertEquals("it stands there", seen.last(), ink("line") to ink("ring"))
            }
        }) {
            Page {
                val kept = rememberSaveableStateHolder()
                if (isShown) kept.SaveableStateProvider("page") {
                    Column(Modifier.testTag("line").size(300.dp, 80.dp)) { HLSparkline(listOf(3.0, 5.0, 4.0, 7.0, 6.0, 8.0), tint = HLText.primary) }
                    Column(Modifier.testTag("ring").padding(8.dp)) { HLRing(0.8, side = 92.dp, value = "8/10", tint = HLText.primary) }
                }
            }
        }
    }

    @Test
    fun `the check is written into its disc and ends as the symbol itself`() {
        var isConfirmed by mutableStateOf(false)
        capture("motion-check", before = {
            frameByFrame {
                fun green() = picture().part(bounds("check")).let { part -> (0 until part.width step 3).sumOf { x -> (0 until part.height step 3).count { y -> android.graphics.Color.red(part.getPixel(x, y)) < 100 } } }
                assertEquals("nothing is there before", 0, green())
                val title = bounds("title")
                runOnUiThread { isConfirmed = true }
                val seen = record(40) {
                    assertEquals("the text beside it stays", title, bounds("title"))
                    green()
                }
                assertTrue("the disc is larger before the check is cut into it: $seen", seen.max() > seen.last() * 1.1)
                assertTrue(picture().part(bounds("check")).sameAs(picture().part(bounds("symbol"))))
            }
        }) {
            Page {
                Box(Modifier.testTag("check")) { HLConfirmGlyph(isConfirmed, font = Font.hlIcon(96.dp), foregroundStyle = HLColor.statusOK) }
                Row {
                    Text("Lisinopril", Modifier.alignByBaseline().testTag("title"))
                    HLConfirmGlyph(isConfirmed, Modifier.alignByBaseline(), font = Font.hlIcon(HLIconSize.cover), foregroundStyle = HLColor.statusOK)
                }
                Image("checkmark.circle.fill", Modifier.testTag("symbol"), Font.hlIcon(96.dp), HLColor.statusOK)
            }
        }
    }

    @Test
    fun `the rows below one that goes glide up`() {
        var rows by mutableStateOf(listOf("a", "b", "c"))
        capture("motion-rows", before = {
            frameByFrame {
                val from = bounds("c").top
                runOnUiThread { rows = listOf("a", "c") }
                val seen = record(30) { bounds("c").top }
                assertTrue("it glides: $seen", seen.distinct().size >= 5 && seen.zipWithNext().all { (a, b) -> b <= a + 0.5f })
                assertTrue("by one row: from $from to ${seen.last()}", from - seen.last() > 100)
            }
        }) {
            view = LocalView.current
            HLFormList(rows, key = { it }) { Text(it, Modifier.testTag(it)) }
        }
    }
}
