package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `.minimumScaleFactor`: half of the size is half of what is drawn, at every size of the text. */
class TextScaleTest(variant: CaptureVariant) : ScreenCapture(variant) {
    private fun isCut(room: Float): Boolean {
        var shrunk: TextLayoutResult? = null
        capture("harness-text-scale") {
            var natural by remember { mutableIntStateOf(0) }
            Column {
                Text("überfällig", font = Font.hlMetric(Font.TextStyle.title), lineLimit = 1, onTextLayout = { natural = it.size.width })
                Box(Modifier.width(with(LocalDensity.current) { (natural * room).toDp() })) {
                    Text("überfällig", font = Font.hlMetric(Font.TextStyle.title), lineLimit = 1, minimumScaleFactor = 0.5f, onTextLayout = { shrunk = it })
                }
            }
        }
        return checkNotNull(shrunk).isLineEllipsized(0)
    }

    @Test
    fun `a word shrinks to half before it is cut`() = assertFalse(isCut(room = 0.56f))

    @Test
    fun `below that it is cut`() = assertTrue(isCut(room = 0.4f))

    /** With a second line to go to SwiftUI breaks the word, "Genesungsabstan" over "d". */
    @Test
    fun `a word shrinks before it loses letters to the next line`() {
        var laid: TextLayoutResult? = null
        capture("harness-text-scale") {
            var natural by remember { mutableIntStateOf(0) }
            Column {
                Text("Genesungsabstand", lineLimit = 1, onTextLayout = { natural = it.size.width })
                Box(Modifier.width(with(LocalDensity.current) { (natural * 0.9f).toDp() })) {
                    Text("Genesungsabstand", lineLimit = 2, minimumScaleFactor = 0.7f, onTextLayout = { laid = it })
                }
            }
        }
        assertEquals(1, checkNotNull(laid).lineCount)
    }
}
