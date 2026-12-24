package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.LocaleFormats
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLStatGridFigureTests {
    @Before
    fun setUp() {
        LocaleFormats.current = IcuFormats
    }

    private fun columns(count: Int, width: Int, size: DynamicTypeSize = DynamicTypeSize.large) =
        HLStatGrid.columns(count, size, width.dp, HLLayout.statCellWideMinWidth)

    @Test
    fun `four figures of a night stand two by two on a phone, side by side on a wide page`() =
        assertEquals(listOf(2, 2, 4), listOf(256, 376, 656).map { columns(4, it) })

    @Test
    fun `the figures of a workout never leave one cell alone where one column fewer closes the row`() {
        assertEquals(listOf(2, 3, 2, 4), listOf(columns(2, 408), columns(6, 408), columns(4, 408), columns(6, 688)))
        assertEquals(2, columns(4, 408, DynamicTypeSize.accessibility2))
    }

    @Test
    fun `at the accessibility sizes a word gets the room it needs, from AX3 on the whole row`() {
        assertEquals(listOf(1, 2), listOf(256, 338).map { columns(4, it, DynamicTypeSize.accessibility1) })
        for (size in listOf(DynamicTypeSize.accessibility3, DynamicTypeSize.accessibility5)) assertEquals(listOf(1, 1), listOf(338, 688).map { columns(4, it, size) })
        assertEquals("short figures stay two by two", 2, HLStatGrid.columns(4, DynamicTypeSize.accessibility5, 338.dp))
    }

    @Test
    fun `short figures keep their one row`() = listOf(376.dp, 256.dp).forEach { assertEquals(4, HLStatGrid.columns(4, DynamicTypeSize.large, it)) }

    @Test
    fun `a number and its unit part into the two lines of the cell, and the note is read last`() {
        val distance = HLStatCell("Strecke", 12.345, HLUnit.Kilometers, fractionDigits = 1..1, locale = Locale.GERMANY)
        assertEquals("12,3" to "km", distance.value to distance.unit)
        val usual = HLStatCell("Üblich", 4200.0, HLUnit.Plain, fractionDigits = 0..0, note = "3.100 bis 5.200", locale = Locale.GERMANY)
        assertTrue(usual.unit.isNullOrEmpty())
        assertTrue(HLStatTile.spokenText(usual).endsWith("3.100 bis 5.200"))
    }
}
// WorkoutDetailView.figureCells: with the workouts
