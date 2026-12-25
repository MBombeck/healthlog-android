package dev.healthlog.android.screens.insights

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.sub.EcgWaveformMath
import dev.healthlog.android.util.localized
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The curve of a recording: where it runs, and nothing about what it means. */
class EcgWaveformMathTests : ScreensTest() {
    private val size = Size(300f, 100f)

    @Test
    fun `a strip fills its own span, and a flat one stands in the middle`() {
        assertEquals(listOf(0.0, 0.25, 0.5, 0.75, 1.0), EcgWaveformMath.normalized(listOf(-100.0, -50.0, 0.0, 50.0, 100.0)))
        assertEquals(listOf(0.5, 0.5, 0.5), EcgWaveformMath.normalized(listOf(42.0, 42.0, 42.0)))
        assertEquals(listOf(0.5), EcgWaveformMath.normalized(listOf(7.0)))
        assertTrue(EcgWaveformMath.normalized(emptyList()).isEmpty())
    }

    @Test
    fun `the curve runs from edge to edge inside the inset, the peak on top`() {
        val points = EcgWaveformMath.points(listOf(-100.0, -50.0, 0.0, 50.0, 100.0), size, verticalInset = 8f)
        assertEquals(Offset(0f, 92f), points.first())
        assertEquals(Offset(300f, 8f), points.last())
        assertTrue(EcgWaveformMath.points(listOf(10.0, 10.0, 10.0), size, 8f).all { it.y == 50f })
        val long = EcgWaveformMath.points(List(2500) { sin(it / 12.0) * 400 }, size, 8f)
        assertEquals(300f, long.last().x, 0.001f)
    }

    @Test
    fun `without two samples or without a surface there is no curve`() {
        assertTrue(EcgWaveformMath.points(emptyList(), size, 8f).isEmpty())
        assertTrue(EcgWaveformMath.points(listOf(1.0), size, 8f).isEmpty())
        assertTrue(EcgWaveformMath.points(listOf(1.0, 2.0), Size.Zero, 8f).isEmpty())
    }

    @Test
    fun `it is spoken of as the result of the device`() {
        val spoken = localized("insights.ecg.waveform.a11y %@ %@ %@ %@", "A", "B", "C", "D")
        assertTrue(spoken, "A" in spoken && "D" in spoken && "aufgezeichnetes Ergebnis" in spoken)
    }
}
