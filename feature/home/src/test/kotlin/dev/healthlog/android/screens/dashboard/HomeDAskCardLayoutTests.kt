package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLAskRowBudget
import dev.healthlog.android.designsystem.HLCompactActionPair
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.TodayAsksLayout.Form
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The row of an ask: beside its buttons, or above them. */
class HomeDAskCardLayoutTests : RuleTest() {
    private fun row(window: Int): Dp = HLPage.contentWidth(window.dp, HLPageWidth.surface) - HLLayout.cardInset * 2
    private val pair = HLCompactActionPair.pairWidth()
    private fun form(row: Dp, meta: Dp, large: Boolean = false, pair: Dp = this.pair) = TodayAsksLayout.form(rowWidth = row, widestMeta = meta, pairWidth = pair, isAccessibilitySize = large)

    @Test
    fun `one line where the state fits whole beside the buttons, else the card stacks`() {
        assertEquals(76.dp * 2 + HLLayout.buttonGap, pair)
        for (window in listOf(360, 375, 402, 440, 669, 1376)) assertEquals("$window", Form.oneLine, form(row(window), 93.dp))
        val room = HLAskRowBudget.textRoom(rowWidth = row(360), pairWidth = pair)
        assertEquals(Form.oneLine, form(row(360), room))
        assertEquals(Form.stacked, form(row(360), room + 1.dp))
        assertEquals(Form.stacked, form(row(402), 330.dp))
        assertEquals(Form.stacked, form(1376.dp, 93.dp, large = true))
        // Not measured yet.
        assertEquals(Form.oneLine, form(0.dp, 0.dp))
        assertTrue(TodayAsksLayout.rowSpacing(Form.oneLine) < TodayAsksLayout.rowSpacing(Form.stacked))
    }

    @Test
    fun `asks with one button each keep room for one`() {
        val asks = HomeDFixtures.asks(HomeDFixtures.asksJSON)
        val lone = asks.first().let { it.copy(actions = it.actions.take(1)) }
        assertEquals(76.dp, TodayAsksLayout.buttonsWidth(listOf(lone), 76.dp))
        assertEquals(Form.oneLine, form(row(402), 180.dp, pair = 76.dp))
        assertEquals(pair, TodayAsksLayout.buttonsWidth(listOf(lone, asks[1]), 76.dp))
        assertEquals(asks.first().body, TodayAsksPresentation.meta(asks.first()))
    }
}
