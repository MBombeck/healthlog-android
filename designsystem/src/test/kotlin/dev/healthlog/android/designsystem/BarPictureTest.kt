package dev.healthlog.android.designsystem

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as PixelColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedElement
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What stands in a bar, measured in the picture: against the pictures of the iPhone, and against what lies behind the bar. */
class BarPictureTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private fun picture(name: String): Bitmap = BitmapFactory.decodeFile(File("build/outputs/captures/$name/${variant.name}.png").path)

    /** Three pixels are one point. */
    private fun Bitmap.at(x: Double, y: Double): Int = getPixel((x * 3).toInt(), (y * 3).toInt())

    private fun CapturedScreen.element(id: String): CapturedElement = elements.first { it.id == id }

    /**
     * docs/screenshots/iphone-sharing-light.png of iOS 1.7.3: a horizontal cut
     * through an arm of the arrow is 3.5 points, the disc goes from
     * (244, 242, 238) at its edge to (248, 246, 242) in its middle.
     */
    @Test
    fun `the back button is as fine and as quiet as on the iPhone`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val screen = capture("harness-bar-back") { HLNavigationPage({}, title = "Titel") { HLPage { Text("Seite") } } }
        val frame = screen.element("BackButton").frame
        val picture = picture("harness-bar-back")
        val middle = frame.x + frame.width / 2
        val row = ((frame.y + frame.height / 2 - 5) * 3).toInt()
        val ink = (((middle - 14) * 3).toInt()..((middle + 14) * 3).toInt()).sumOf { maxOf(0.0, 1.0 - PixelColor.green(picture.getPixel(it, row)) / 244.0) } / 3
        assertTrue("an arm of the arrow is $ink wide", ink in 3.2..3.9)
        val disc = picture.at(middle - 14, frame.y + frame.height / 2)
        for ((channel, value, there) in listOf(
            Triple("red", PixelColor.red(disc), 244..249), Triple("green", PixelColor.green(disc), 242..248), Triple("blue", PixelColor.blue(disc), 238..245),
        )) assertTrue("the disc has $value in $channel", value in there)
    }

    /** The buttons of the system's bar keep their size and their ink at every text size. */
    @Test
    fun `the actions of a page are as large as its back button`() {
        val actions = HLTabHeaderActions(HLTabHeaderAction.fullScreen("Vollbild", "bar.fullScreen") {}, HLTabHeaderAction.more(identifier = "bar.more") { Button("Eins") {} })
        val screen = capture("harness-bar-actions") { HLNavigationPage({}, title = "Titel", actions = actions) { HLPage { Text("Seite") } } }
        val back = screen.element("BackButton").frame
        for (id in listOf("bar.fullScreen", "bar.more")) {
            val frame = screen.element(id).frame
            assertEquals("$id is ${frame.width} wide", back.width, frame.width, 0.5)
            assertEquals("$id is ${frame.height} high", back.height, frame.height, 0.5)
            assertEquals("$id stands in the line of the back button", back.y, frame.y, 0.5)
        }
    }

    /** The outlined button has no surface of its own. Nothing of the page may stand in its words, whatever the phone can blur. */
    @Test
    fun `behind the buttons at the bottom stands the colour of the page`() = standsOnThePage("harness-bottom-bar", blurs = false)

    @Test
    fun `also where the phone blurs`() = standsOnThePage("harness-bottom-bar-blur", blurs = true)

    private fun standsOnThePage(name: String, blurs: Boolean) {
        val screen = capture(name) {
            CompositionLocalProvider(LocalHLDrawsBlur provides blurs) {
                HlBottomBar(bar = { HLButton("Ablehnen", Modifier.testTag("bar.decline"), variant = HLButton.Variant.secondary) {} }) {
                    Box(Modifier.fillMaxSize().background(Color.Red))
                }
            }
        }
        val frame = screen.element("bar.decline").frame
        val inside = picture(name).at(frame.x + 24, frame.y + frame.height / 2)
        val page = HLSurface.primary.toArgb()
        for (shift in listOf(0, 8, 16)) {
            assertTrue("the page is ${hex(page)}, the button shows ${hex(inside)}", abs((page shr shift and 0xFF) - (inside shr shift and 0xFF)) <= 2)
        }
    }

    private fun hex(colour: Int) = Integer.toHexString(colour)

    /** Dashboard, Medications and More carry their title in the page. Its words scrolled through the clock. */
    @Test
    fun `under the status bar stands the page, on a page without a bar too`() {
        capture("harness-status-bar") { HLNavigationPage(onBack = null) { HLPage { Box(Modifier.fillMaxWidth().height(2000.dp).offset(y = (-200).dp).background(Color.Red)) } } }
        val picture = picture("harness-status-bar")
        val page = HLSurface.primary.toArgb()
        for (y in listOf(4.0, CaptureVariant.TOP_INSET / 2.0, CaptureVariant.TOP_INSET - 4.0)) assertEquals("at $y stands ${hex(picture.at(200.0, y))}", hex(page), hex(picture.at(200.0, y)))
        assertEquals("the page itself is red", hex(Color.Red.toArgb()), hex(picture.at(200.0, 300.0)))
    }

    /** The frame of the system's text field. */
    @Test
    fun `a field with a rounded border is as high as the one of the system`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val screen = capture("harness-rounded-border") { HLPage { TextField("LÖSCHEN", "", {}, Modifier.testTag("field").hlRoundedBorder(), Font.hlBody) } }
        val frame = screen.element("field").frame
        assertEquals(34.0, frame.height, 0.5)
        assertEquals((402.dp - HLLayout.pageMargin * 2).value.toDouble(), frame.width, 0.5)
    }
}
