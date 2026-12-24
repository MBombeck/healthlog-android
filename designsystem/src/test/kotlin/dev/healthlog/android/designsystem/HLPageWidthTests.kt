package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLPageWidthTests {
    private val widths = ModuleWidths.all

    @Test
    fun `not readable is the surface width`() {
        assertEquals(listOf(HLPageWidth.readable, HLPageWidth.surface), listOf(HLPageWidth(readable = true), HLPageWidth(readable = false)))
        assertEquals(listOf(720.dp, 1248.dp), HLPageWidth.entries.map { it.maximumContentWidth })
    }

    @Test
    fun `the content width is the page less its margins, at most the maximum`() {
        for (page in widths) {
            val inner = page - HLLayout.pageMargin * 2
            assertEquals(minOf(inner, 720.dp), HLPage.contentWidth(page, HLPageWidth.readable))
            assertEquals(minOf(inner, 1248.dp), HLPage.contentWidth(page, HLPageWidth.surface))
            assertEquals("a readable page measures what the list margins measure", HLPageMargins.contentWidth(page), HLPage.contentWidth(page, HLPageWidth.readable))
        }
    }

    @Test
    fun `the side inset is the page margin, more where the content stands centred`() {
        for (page in widths) {
            for (width in HLPageWidth.entries) {
                val inset = HLPage.sideInset(page, width)
                assertTrue(inset >= HLLayout.pageMargin)
                assertEquals(page.value, (inset * 2 + HLPage.contentWidth(page, width)).value, 0.001f)
            }
            assertEquals(HLPageMargins.side(page), HLPage.sideInset(page, HLPageWidth.readable))
        }
        assertEquals(261.dp, HLPage.sideInset(1770.dp, HLPageWidth.surface))
        for (width in HLPageWidth.entries) assertEquals(16.dp to 408.dp, HLPage.sideInset(440.dp, width) to HLPage.contentWidth(440.dp, width))
    }

    @Test
    fun `pair and supporting stand side by side from two modules on, the first rule keeps its border`() {
        fun beside(columns: HLPageColumns) = widths.map { columns.arrangement(it) == HLPageColumns.Arrangement.sideBySide }
        assertEquals(widths.map { it >= HLLayout.pairMinimum }, beside(HLPageColumns.pair))
        assertEquals(widths.map { it >= HLLayout.pairMinimum }, beside(HLPageColumns.supporting))
        assertEquals(widths.map { it >= 736.dp }, beside(HLPageColumns.sideBySide))
        assertEquals(widths.map { false }, beside(HLPageColumns.single))
    }

    @Test
    fun `halves at every width, for supporting two thirds and at most 400 from four modules on`() {
        for (content in widths) {
            for (columns in listOf(HLPageColumns.pair, HLPageColumns.sideBySide)) {
                assertEquals(HLPageColumns.columnWidth(content) to HLPageColumns.columnWidth(content), columns.columnWidths(content))
            }
            val (leading, trailing) = HLPageColumns.supporting.columnWidths(content)
            assertEquals(content.value, (leading + trailing + HLLayout.cardGap).value, 0.001f)
            if (content >= HLLayout.quadMinimum) {
                assertEquals(minOf(400.dp, (content - HLLayout.cardGap) / 3), trailing)
                assertTrue(leading > trailing)
            } else {
                assertEquals(leading, trailing)
            }
        }
    }

    @Test
    fun `from AX3 on pair and supporting stack, at AX1 supporting keeps halves`() {
        assertEquals(HLPageColumns.Arrangement.stacked, HLPageColumns.pair.arrangement(1344.dp, DynamicTypeSize.accessibility3))
        assertEquals(HLPageColumns.Arrangement.stacked, HLPageColumns.supporting.arrangement(1344.dp, DynamicTypeSize.accessibility5))
        assertEquals(HLPageColumns.Arrangement.sideBySide, HLPageColumns.pair.arrangement(1344.dp, DynamicTypeSize.accessibility1))
        val (leading, trailing) = HLPageColumns.supporting.columnWidths(1344.dp, DynamicTypeSize.accessibility1)
        assertEquals(leading, trailing)
    }

    @Test
    fun `side by side the leading column reads first for every two-column rule`() {
        for (columns in listOf(HLPageColumns.pair, HLPageColumns.supporting, HLPageColumns.sideBySide)) {
            assertEquals(1f to 0f, columns.readingPriority(leading = true) to columns.readingPriority(leading = false))
        }
        assertEquals(0f, HLPageColumns.single.readingPriority(leading = true))
    }
}
