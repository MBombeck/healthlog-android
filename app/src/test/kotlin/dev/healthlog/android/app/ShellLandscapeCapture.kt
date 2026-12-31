package dev.healthlog.android.app

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.TabBarMetrics
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar on a phone that lies on its side, and at the largest text size there. */
class ShellLandscapeCapture(variant: CaptureVariant) : ScreenCapture(variant, size = IntSize(CaptureVariant.HEIGHT, CaptureVariant.WIDTH)) {
    @Test
    fun bar() {
        val screen = capture("shell-landscape") { AuthenticatedShell(remember { ShellCapture.container() }) }
        val bar = screen.elements.filter { it.id in listOf("house", "pills", "plus.circle", "sparkles", "ellipsis") }.sortedBy { it.frame.x }
        assertEquals(5, bar.size)
        assertTrue("$bar", bar.zipWithNext().all { (left, right) -> left.frame.x + left.frame.width <= right.frame.x + TabBarMetrics.overlap.value + 0.5 })
        val plus = bar[2].frame
        assertEquals(TabBarMetrics.actionDiameter.value.toDouble(), plus.width, 0.5)
        assertEquals(TabBarMetrics.actionDiameter.value.toDouble(), plus.height, 0.5)
    }
}
