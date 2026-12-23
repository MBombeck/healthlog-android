package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLFlowLayoutTests {
    private fun size(width: Int, height: Int = 20) = IntSize(width, height)

    @Test
    fun `children stand side by side and move to the next line when the width runs out`() {
        val frames = HLFlowLayout.frames(listOf(size(50), size(50), size(50)), width = 120, spacing = 8)
        assertEquals(listOf(IntOffset(0, 0), IntOffset(58, 0), IntOffset(0, 28)), frames.map { it.topLeft })
        assertTrue(frames.all { it.size == size(50) })
    }

    @Test
    fun `a line that fits exactly is not broken`() {
        val frames = HLFlowLayout.frames(listOf(size(56), size(56)), width = 120, spacing = 8)
        assertEquals(listOf(0, 0), frames.map { it.top })
        assertEquals(120, frames.last().right)
    }

    @Test
    fun `a child wider than the line gets the line's width and no more`() {
        val frames = HLFlowLayout.frames(listOf(size(40), size(300), size(40)), width = 120, spacing = 8)
        assertEquals(120, frames[1].width)
        assertEquals(0, frames[1].left)
        assertEquals(listOf(0, 28, 56), frames.map { it.top })
    }

    @Test
    fun `children of unequal height are centred on their line`() {
        val frames = HLFlowLayout.frames(listOf(size(40, 20), size(40, 40), size(40, 20)), width = 200, spacing = 8)
        assertEquals(listOf(10, 0, 10), frames.map { it.top })
    }

    @Test
    fun `the gap between lines is the gap between children unless one is named`() {
        val sizes = listOf(size(100), size(100))
        assertEquals(28, HLFlowLayout.frames(sizes, width = 120, spacing = 8)[1].top)
        assertEquals(20, HLFlowLayout.frames(sizes, width = 120, spacing = 8, lineSpacing = 0)[1].top)
    }

    @Test
    fun `nothing to lay out gives nothing`() = assertTrue(HLFlowLayout.frames(emptyList(), width = 120, spacing = 8).isEmpty())
}
