package dev.healthlog.android.designsystem

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.Frame
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What only the picture tells: how dark something is drawn. */
class DrawnInkTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    @Before
    fun lightOnly() = assumeTrue(variant == CaptureVariant.germanLight)

    /** The darkest point inside [frame], from 0 to 255. */
    private fun darkest(screen: CapturedScreen, frame: Frame): Int {
        val picture = BitmapFactory.decodeFile("build/outputs/captures/${screen.name}/${variant.name}.png")
        val scale = picture.width.toDouble() / screen.width
        val columns = (frame.x * scale).toInt()..<((frame.x + frame.width) * scale).toInt()
        val lines = (frame.y * scale).toInt()..<((frame.y + frame.height) * scale).toInt()
        return lines.minOf { y -> columns.minOf { x -> picture.getPixel(x, y).let { ((it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF)) / 3 } } }
    }

    /** In the pictures of the iPhone the arrow that leads on is (91, 88, 84) and one that does not (165, 163, 158). */
    @Test
    fun `an arrow that leads nowhere is half as strong, and the title is in the ink of the app`() {
        val screen = capture("harness-stepper") {
            Box(Modifier.fillMaxSize().background(HLSurface.primary)) {
                HLStepperHeader("Frage 3 von 9", canGoNext = false, identifier = "step", previous = {}, next = {})
            }
        }
        val leads = darkest(screen, screen.elements.first { it.id == "step.previous" }.frame)
        val rests = darkest(screen, screen.elements.first { it.id == "step.next" }.frame)
        assertEquals(leads + (242 - leads) / 2.0, rests.toDouble(), 12.0)
        val title = darkest(screen, screen.texts.first { it.text == "Frage 3 von 9" }.frame)
        assertTrue("$title is black", title in 50..90)
    }

    /** Without a blur the page itself stands behind the title, however dark what scrolls there is. */
    @Test
    fun `nothing is read through the title of a bar`() {
        val screen = capture("harness-scroll-edge") {
            HLNavigationPage(onBack = null, title = "Titel") { Box(Modifier.fillMaxSize().background(Color.Black)) }
        }
        val title = screen.texts.first { it.text == "Titel" }.frame
        assertTrue(darkest(screen, title.copy(x = title.x - 60, width = 40.0)) > 230)
        // Under the bar it is what it is.
        assertTrue(darkest(screen, title.copy(y = title.y + 80)) < 10)
    }

    /** With a blur it is as strong down there, and gone where the bar ends. */
    @Test
    fun `the blur under a bar keeps its strength down to the title`() {
        val strength = listOf(0f, 0.4f, 0.8f, 1f).map { HLScrollEdge.intensity(at = it, solid = 0.8f) }
        assertEquals(listOf(1f, 1f, 1f, 0f), strength)
        assertTrue(HLScrollEdge.intensity(at = 0.9f, solid = 0.8f) in 0.1f..0.9f)
    }
}
