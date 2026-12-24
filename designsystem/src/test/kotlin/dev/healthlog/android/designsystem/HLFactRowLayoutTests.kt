package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

/** The sizes of whole rows are held against SwiftUI in [HLBlockSizesTest]. */
class HLFactRowLayoutTests {
    private fun arrangement(labelWidth: Float, valueWidth: Float, lines: Float) =
        HLFactRowLayout.arrangement(available = 320f, labelWidth = labelWidth, valueWidth = valueWidth) { lines }

    @Test
    fun `a value that fits stays on the label's line`() =
        assertEquals(HLFactRowLayout.Arrangement.beside, arrangement(labelWidth = 120f, valueWidth = 80f, lines = 1f))

    @Test
    fun `a value a little too long wraps beside the label`() =
        assertEquals(HLFactRowLayout.Arrangement.besideWrapped, arrangement(labelWidth = 80f, valueWidth = 260f, lines = 2f))

    @Test
    fun `a value that needs more than two lines beside the label moves under it`() =
        assertEquals(HLFactRowLayout.Arrangement.stacked, arrangement(labelWidth = 120f, valueWidth = 700f, lines = 4f))

    @Test
    fun `a label that leaves too little room for the value puts the value under it`() =
        assertEquals(HLFactRowLayout.Arrangement.stacked, arrangement(labelWidth = 220f, valueWidth = 140f, lines = 1f))

    @Test
    fun `a detail line is quieter than the value`() = assertEquals(HLTextRole.rowSubtitle, HLFactRow.detailRole)
}
