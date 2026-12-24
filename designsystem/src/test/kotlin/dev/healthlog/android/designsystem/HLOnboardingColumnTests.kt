package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HLOnboardingColumnTests {
    @Test
    fun `the column fills up to 540 and stands centred beyond it, and never holds two columns`() {
        assertEquals(540.dp, HLLayout.onboardingColumnWidth)
        for (window in ModuleWidths.all) {
            val width = HLOnboardingColumn.width(window)
            assertEquals(minOf(window, 540.dp), width)
            assertEquals(window, width + HLOnboardingColumn.sideInset(window) * 2)
            assertEquals(HLLayoutStage.single, HLLayout.stage(width - HLLayout.pageMargin * 2))
        }
    }

    @Test
    fun `the edges of a setup screen match a readable page up to the column width`() {
        for (window in ModuleWidths.all.filter { it <= 540.dp }) {
            assertEquals(HLPage.sideInset(window, HLPageWidth.readable), HLOnboardingColumn.sideInset(window) + HLLayout.pageMargin)
            assertEquals(HLPage.contentWidth(window, HLPageWidth.readable), HLOnboardingColumn.width(window) - HLLayout.pageMargin * 2)
        }
    }

    @Test
    fun `an unmeasured container gives an empty column`() {
        assertEquals(listOf(0.dp, 0.dp, 0.dp), listOf(HLOnboardingColumn.width(0.dp), HLOnboardingColumn.sideInset(0.dp), HLOnboardingColumn.width((-10).dp)))
    }
}
