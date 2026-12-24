package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLLayoutStage.pair
import dev.healthlog.android.designsystem.HLLayoutStage.quad
import dev.healthlog.android.designsystem.HLLayoutStage.single
import dev.healthlog.android.designsystem.HLLayoutStage.triple
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLLayoutStageTests {
    private val stages = List(6) { single } + List(11) { pair } + List(8) { triple } + List(4) { quad }

    @Test
    fun `the stage at every width of the list`() {
        assertEquals(stages, ModuleWidths.all.map { HLLayout.stage(it) })
        for (width in ModuleWidths.all) {
            assertEquals(HLLayout.stage(width), HLLayout.stage(width, DynamicTypeSize.large))
            assertEquals(floor((width.value + 16) / 316).toInt().coerceIn(1, 4), HLLayout.stage(width).modules)
            assertTrue(width >= HLLayout.stage(width).minimumWidth)
        }
    }

    @Test
    fun `an action of a card is at most 320 wide from two modules on, and unlimited on the phone`() =
        ModuleWidths.all.forEach { assertEquals("$it", if (it >= 616.dp) 320.dp else null, HLLayout.actionWidthLimit(it)) }

    @Test
    fun `an unmeasured page and the largest type keep the whole width`() {
        assertEquals(null, HLLayout.actionWidthLimit(null))
        assertEquals(null, HLLayout.actionWidthLimit(1024.dp, DynamicTypeSize.accessibility3))
        assertEquals(320.dp, HLLayout.actionWidthLimit(1024.dp, DynamicTypeSize.accessibility1))
    }

    @Test
    fun `the tokens derive from the module and the card gap`() {
        assertEquals(listOf(300.dp, 16.dp, 32.dp), listOf(HLLayout.module, HLLayout.cardGap, HLLayout.paneGap))
        assertEquals(listOf(616.dp, 932.dp, 1248.dp), listOf(HLLayout.pairMinimum, HLLayout.tripleMinimum, HLLayout.quadMinimum))
        assertEquals(listOf(1248.dp, 736.dp), listOf(HLLayout.surfaceMaxWidth, HLLayout.todayTilesFirstMinimum))
        assertEquals(listOf(0.dp, HLLayout.pairMinimum, HLLayout.tripleMinimum, HLLayout.quadMinimum), HLLayoutStage.entries.map { it.minimumWidth })
    }

    @Test
    fun `on the phone every width is one module`() = listOf(288.dp, 370.dp, 408.dp, 434.dp).forEach { assertEquals(single, HLLayout.stage(it)) }

    @Test
    fun `from the first accessibility size at most two modules, from AX3 one`() {
        val widest = mapOf(
            DynamicTypeSize.large to quad, DynamicTypeSize.xxxLarge to quad, DynamicTypeSize.accessibility1 to pair,
            DynamicTypeSize.accessibility2 to pair, DynamicTypeSize.accessibility3 to single, DynamicTypeSize.accessibility5 to single,
        )
        for ((size, stage) in widest) {
            assertEquals(stage, HLLayout.stage(1770.dp, size))
            assertEquals("never raised", single, HLLayout.stage(440.dp, size))
            assertEquals(minOf(pair, stage), HLLayout.stage(700.dp, size))
        }
    }

    @Test
    fun `an unmeasured or broken width is one module`() =
        listOf(0.dp, (-40).dp, Dp.Infinity, Dp.Unspecified).forEach { assertEquals(single, HLLayout.stage(it)) }

    @Test
    fun `a hero is at most 320 in a low window, 360 in every other and before it is measured`() {
        for (height in listOf(402, 667, 678, 699)) assertEquals(320.dp, HLLayout.heroSide(height.dp))
        for (height in listOf(0, 700, 812, 874, 951, 956, 1133, 1376)) assertEquals(360.dp, HLLayout.heroSide(height.dp))
    }
}
// sidebarWidth, sidebarBesideMinimum: the sidebar of the iPad
