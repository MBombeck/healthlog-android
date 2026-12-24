package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small rules of the parts the pages are built of. */
class HLPartRulesTests {
    @Test
    fun `the role of a chart decides its height, only the main one grows on a wide page`() {
        assertEquals(listOf(220.dp, 220.dp, 36.dp, 64.dp), HLChartRole.entries.map { HLChartStyle.height(it, visibleHeight = 874.dp, width = 370.dp) })
        fun main(visible: Dp, width: Dp) = HLChartStyle.height(HLChartRole.main, visible, width)
        assertEquals(704.dp, HLChartStyle.mainGrowthMinimumWidth)
        assertEquals("just under the border", 220.dp, main(800.dp, 703.dp))
        assertEquals("two fifths of the page", 320.dp, main(800.dp, 704.dp))
        assertEquals("never past its maximum", 360.dp, main(1200.dp, 900.dp))
        assertEquals("never under the regular height", 220.dp, main(400.dp, 900.dp))
        assertEquals("unmeasured", 220.dp, HLChartStyle.height(width = 900.dp))
        for (role in HLChartRole.entries - HLChartRole.main) assertEquals(HLChartStyle.height(role), HLChartStyle.height(role, 1200.dp, 1000.dp))
    }

    @Test
    fun `the bar names the page once its title has gone under it`() {
        assertEquals(HLLayout.pageTop + HLLayout.iconButton, HLPushedPageHead.titleBottom)
        assertEquals(listOf(false, false, true), listOf(0.dp, 55.dp, 56.dp).map(HLPushedPageHead::barNamesPage))
    }

    @Test
    fun `send stands only while there is something to send, and once per answer`() {
        assertEquals(listOf(false, false, true, false), listOf("" to false, " \n" to false, "a" to false, "a" to true).map { (text, busy) -> HLComposerRules.canSend(text, busy) })
        assertEquals(listOf(false, false, true, true), listOf("" to false, " \n" to false, "a" to false, "" to true).map { (text, busy) -> HLComposerRules.showsSend(text, busy) })
        assertEquals(listOf(1..6, 1..3), listOf(DynamicTypeSize.xxxLarge, DynamicTypeSize.accessibility1).map(HLComposerRules::lineLimit))
    }

    @Test
    fun `a strip fades only at the ends that are cut`() {
        assertEquals(false to true, HLEdgeFade.cutEnds(offset = 0f, visible = 300f, content = 500f))
        assertEquals(true to true, HLEdgeFade.cutEnds(offset = 100f, visible = 300f, content = 500f))
        assertEquals(true to false, HLEdgeFade.cutEnds(offset = 200f, visible = 300f, content = 500f))
        assertEquals(false to false, HLEdgeFade.cutEnds(offset = 0f, visible = 300f, content = 300f))
    }

    @Test
    fun `the compact pair counts with its exact width`() {
        assertTrue(HLCompactActionPair.labelFits(68.dp))
        assertFalse(HLCompactActionPair.labelFits(68.1.dp))
        assertEquals(160.dp to 76.dp, HLCompactActionPair.pairWidth() to HLCompactActionPair.pairWidth(hasSecondary = false))
        assertEquals(152.dp to 0.dp, HLAskRowBudget.textRoom(320.dp, 160.dp) to HLAskRowBudget.textRoom(100.dp, 160.dp))
    }

    @Test
    fun `a sparkline keeps a calm series calm and never goes below zero for one that does not`() {
        assertEquals(0.0..1.0, HLSparkline.yDomain(emptyList()))
        assertEquals(0.0..1.0, HLSparkline.yDomain(listOf(Double.NaN)))
        assertEquals(9.5..20.5, HLSparkline.yDomain(listOf(10.0, 20.0)))
        assertEquals("one value stands in the middle", 4.5..5.5, HLSparkline.yDomain(listOf(5.0, 5.0)))
        assertEquals(60.0..80.0, HLSparkline.yDomain(listOf(69.0, 71.0), minimumSpan = 20.0))
        assertEquals("moved up, not cut", 0.0..20.0, HLSparkline.yDomain(listOf(1.0, 3.0), minimumSpan = 20.0))
        assertEquals(-11.0..9.0, HLSparkline.yDomain(listOf(-2.0, 0.0), minimumSpan = 20.0))
    }

    @Test
    fun `empty values are summed up from two modules on, each once`() {
        assertEquals(listOf(false, true), listOf(615.dp, 616.dp).map(HLEmptyValuesRow::stands))
    }

    @Test
    fun `a face is drawn a touch lighter than on the web, never thinner than its floor`() {
        assertEquals(listOf(1.75f, 1.5f), listOf(24.dp, 12.dp).map { HLSleepRatingFaces.strokeWidth(it).value })
    }

    @Test
    fun `a menu label wraps, only a single word keeps its line`() = assertEquals(listOf(null, 1), listOf(false, true).map(HLMenuLabel::lineLimit))
}
