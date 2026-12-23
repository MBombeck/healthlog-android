package dev.healthlog.android.designsystem

import android.view.View
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The field someone types into stays above the keyboard. */
class KeyboardTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var view: View

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    @Composable
    private fun Fields() {
        view = LocalView.current
        for (index in 0 until 10) {
            var text by remember { mutableStateOf("") }
            TextField("Feld $index", text, { text = it }, Modifier.testTag("field.$index").height(56.dp))
        }
    }

    /** Types into the last field that can be seen, then the keyboard comes up. */
    private fun staysVisible(name: String, field: Int, content: @Composable () -> Unit) {
        capture(name, before = {
            waitForIdle()
            onNodeWithTag("field.$field").performClick()
            val before = coordinates("field.$field").boundsInRoot()
            val edge = (CaptureVariant.HEIGHT - KEYBOARD) * 3f
            assertTrue("without the keyboard the field stands lower than its edge: $before", before.top > edge)
            showKeyboard(KEYBOARD, view)
            val bounds = coordinates("field.$field").boundsInRoot()
            assertEquals("the field is whole", before.height, bounds.height, 1f)
            assertTrue("the field ends at ${bounds.bottom}, the keyboard starts at $edge", bounds.bottom <= edge)
            showKeyboard(0, view)
        }, content = content)
    }

    @Test
    fun `on a page`() = staysVisible("keyboard-page", field = 9) { HLNavigationPage({}, title = "Titel") { HLPage { Fields() } } }

    @Test
    fun `on a page without a bar`() = staysVisible("keyboard-root", field = 9) { HLPage { Fields() } }

    @Test
    fun `in a sheet`() = staysVisible("keyboard-sheet", field = 9) {
        Text("Seite")
        Sheet(true, {}) { HLSheetScaffold("Titel") { HLPage { Fields() } } }
    }

    private companion object {
        /** dp, the keyboard of a common phone. */
        const val KEYBOARD = 336
    }
}
