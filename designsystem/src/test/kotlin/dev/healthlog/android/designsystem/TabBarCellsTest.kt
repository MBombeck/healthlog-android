package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words under the signs of the bar, in the languages with the longest ones, from the narrowest phone to a tablet. */
abstract class TabBarWords(variant: CaptureVariant, size: IntSize, private val widths: List<Dp>) : ScreenCapture(variant, size = size) {
    private val languages = listOf(
        listOf("Dashboard", "Medikamente", "Insights", "Mehr"),
        listOf("Inicio", "Medicamentos", "Insights", "Más"),
        listOf("Дом", "Лекарства", "Аналитика", "Ещё"),
        listOf("Overzicht", "Medicatie", "Inzichten", "Meer"),
    )

    protected fun bars(name: String) {
        val measured = mutableListOf<Pair<List<Dp>, TabBarCells>>()
        capture(name) {
            val size = LocalDynamicTypeSize.current.inBar(TabBarMetrics.titleSize)
            val wordWidth = rememberTextWidth(Font.system(size, Font.Weight.medium))
            measured.clear()
            Column {
                for (width in widths) for (words in languages) {
                    val inside = minOf(width, TabBarMetrics.maxWidth) - TabBarMetrics.margin * 2 - TabBarMetrics.inset * 2 - TabBarMetrics.overlap
                    val all = words.take(2) + listOf(null) + words.drop(2)
                    measured += all.map { if (it == null) TabBarMetrics.actionDiameter else wordWidth(it) } to
                        TabBarCells.of(all.map { it?.let(wordWidth) }, inside, smallest = TabBarMetrics.smallestTitle / size)
                    val tabs = all.zip(listOf("house", "pills", "plus.circle", "sparkles", "ellipsis")) { word, sign -> Tab(word ?: "Log", sign, sign, isAction = word == null) }
                    Box(Modifier.width(width).height(86.dp)) { TabView(tabs, "pills", {}) {} }
                }
            }
        }
        assertEquals(widths.size * languages.size, measured.size)
        for ((words, cells) in measured) {
            val middles = cells.widths.indices.map { cells.start(it) + cells.widths[it] / 2 }
            val drawn = words.mapIndexed { index, word -> if (index == 2) word else word * cells.scale }
            for (index in 1..words.lastIndex) {
                val free = middles[index] - middles[index - 1] - (drawn[index] + drawn[index - 1]) / 2
                // Beside the plus half of it does: a word stands below its middle, where the circle has turned away.
                val asked = if (index == 2 || index == 3) TabBarMetrics.titleGap / 2 else TabBarMetrics.titleGap
                assertTrue("$index of $words in $cells: $free", free >= asked - 0.1.dp)
            }
            assertEquals("the plus stays in the middle", (cells.start(4) + cells.widths[4]).value / 2, middles[2].value, 0.1f)
            assertTrue("every tab can be hit: $cells", cells.widths.all { it + TabBarMetrics.overlap >= 48.dp })
        }
    }
}

class TabBarWordsPhoneTest(variant: CaptureVariant) : TabBarWords(variant, IntSize(CaptureVariant.WIDTH, 1100), listOf(320.dp, 360.dp, CaptureVariant.WIDTH.dp)) {
    @Test
    fun `the words keep clear of each other on a phone`() = bars("harness-tab-words-phone")
}

class TabBarWordsWideTest(variant: CaptureVariant) : TabBarWords(variant, IntSize(800, 1280), listOf(673.dp, 800.dp)) {
    @Test
    fun `the words keep clear of each other on an unfolded phone and on a tablet`() = bars("harness-tab-words-wide")
}

class TabBarCellsTest {
    private fun cells(vararg words: Int?, width: Int) = TabBarCells.of(words.map { it?.dp }, width.dp, smallest = 0.8f)

    @Test
    fun `short words leave the tabs as wide as each other`() {
        assertEquals(TabBarCells(List(5) { 68.dp }, 1f), cells(53, 64, null, 38, 25, width = 340))
    }

    @Test
    fun `a long word takes its room from its neighbour and not from the plus`() {
        assertEquals(TabBarCells(listOf(51.dp, 81.dp, 56.dp, 66.dp, 66.dp), 1f), cells(28, 77, null, 38, 25, width = 320))
    }

    @Test
    fun `two long words shrink all of them alike`() {
        val cells = cells(72, 88, null, 51, 34, width = 340)
        assertEquals(0.84f, cells.scale, 0.01f)
        assertEquals(340f, cells.widths.sumOf { it.value.toDouble() }.toFloat(), 0.1f)
        assertEquals(0.8f, cells(100, 100, null, 51, 34, width = 300).scale, 0f)
    }

    @Test
    fun `without the medications the other side keeps its room`() {
        assertEquals(TabBarCells(List(4) { 85.dp }, 1f), cells(53, null, 38, 25, width = 340))
    }
}
