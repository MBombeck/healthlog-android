package dev.healthlog.android.designsystem

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What Compose sees on a phone whose owner removed animations. */
private object Removed : MotionDurationScale {
    override val scaleFactor = 0f
}

/**
 * With "Remove animations" things stand where they belong at once. What iOS
 * puts in the place of a motion is still seen, and a spinner still turns.
 */
class ReducedMotionTest(private val variant: CaptureVariant) : ScreenCapture(variant, Removed) {
    private lateinit var view: View

    @Before
    fun once() {
        assumeTrue(variant == CaptureVariant.germanLight)
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun picture(): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    @Test
    fun `the edge of a card lights up softly instead of a running light`() {
        var taken by mutableIntStateOf(0)
        capture("reduced-beam", before = {
            frameByFrame {
                runOnUiThread { taken = 1 }
                // The middle of the upper edge.
                val light = record(80) { android.graphics.Color.red(picture().getPixel(450, 2)) }
                assertTrue("seen for ${light.count { it > 20 } * FRAME} ms: $light", light.count { it > 20 } * FRAME in 600L..980L)
                assertTrue("it comes on softly: $light", light.count { it in 1 until light.max() } > 10)
                assertEquals(0, light.last())
            }
        }) {
            view = LocalView.current
            Box(Modifier.size(300.dp, 100.dp).hlBorderBeam(taken, 20.dp).background(Color.Black))
        }
    }

    @Test
    fun `a spinner turns`() {
        var isLoading by mutableStateOf(false)
        capture("reduced-spinner", before = {
            frameByFrame {
                runOnUiThread { isLoading = true }
                val pictures = record(40) { picture() }
                val turns = pictures.drop(4).zipWithNext().count { (a, b) -> !a.sameAs(b) }
                assertTrue("it stands still", turns >= 4)
            }
        }) {
            view = LocalView.current
            if (isLoading) ProgressView()
        }
    }

    @Test
    fun `a sheet stands in its place at once`() {
        var isShown by mutableStateOf(false)
        capture("reduced-sheet", before = {
            frameByFrame {
                runOnUiThread { isShown = true }
                record(3) {}
                assertEquals(CaptureVariant.TOP_INSET * 3f, y("sheet"), 1f)
            }
        }) {
            // A page that has asked for the status bar before, as every page of the app has.
            HLNavigationPage(null, title = "Seite") {}
            Sheet(isShown, { isShown = false }) { HLSheetScaffold("Titel", Modifier.testTag("sheet")) { Text("Inhalt") } }
        }
    }

    @Test
    fun `a line stands there at once`() {
        var isShown by mutableStateOf(false)
        capture("reduced-line", before = {
            frameByFrame {
                runOnUiThread { isShown = true }
                while (onAllNodesWithTag("line").fetchSemanticsNodes().isEmpty()) record(1) {}
                val seen = record(20) { picture() }
                assertTrue(seen.all { it.sameAs(seen.first()) })
            }
        }) {
            view = LocalView.current
            Box(Modifier.testTag("line").size(300.dp, 80.dp)) { if (isShown) HLSparkline(listOf(3.0, 5.0, 4.0, 7.0)) }
        }
    }
}
