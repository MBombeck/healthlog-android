package dev.healthlog.android.screens.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.screens.timeline.TimelineRowLabels.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which names a row shows. */
class TimelineRowLabelTests {
    private val measure: (String) -> Dp = { (it.length * 6).dp }
    private fun place(width: Int, vararg candidates: Candidate, inset: Int = 0) = TimelineRowLabels.place(candidates.toList(), width.dp, inset.dp, measure)

    @Test
    fun `the name of the medication runs over its short pieces, whose doses give way`() {
        val labels = place(
            300, Candidate("a", 10.dp, "Mounjaro 5 mg", short = "Mounjaro", isRowName = true), Candidate("b", 40.dp, "7.5 mg"), Candidate("c", 140.dp, "5 mg"),
        )
        assertEquals(listOf("Mounjaro 5 mg", "5 mg"), labels.map { it.text })
    }

    @Test
    fun `a name too long for its row shortens, and below the least width nothing stands`() {
        assertEquals(listOf("Mounjaro"), place(60, Candidate("a", 0.dp, "Mounjaro 5 mg", short = "Mounjaro", isRowName = true)).map { it.text })
        assertTrue(place(30, Candidate("a", 0.dp, "Omega 3 2 capsules", short = "Omega 3", isRowName = true)).isEmpty())
        val crowded = place(
            200, Candidate("m1", 0.dp, "Stomach infection", isMark = true, endAnchor = 6.dp), Candidate("m2", 20.dp, "Cold", isMark = true, endAnchor = 26.dp),
        )
        assertTrue("nothing but the name of a row is cut", crowded.all { measure(it.text) <= it.width })
    }

    @Test
    fun `a mark at the end of the row ends at its dot`() {
        val label = place(280, Candidate("m", 270.dp, "Influenza", isMark = true, endAnchor = 276.dp)).single()
        assertEquals(276.dp - measure("Influenza") to 276.dp, label.x to label.x + label.width)
    }

    @Test
    fun `no two names overlap, and none passes the edges`() {
        for (width in listOf(120, 300, 600)) {
            val candidates = List(12) { Candidate("$it", (it * width / 12).dp, "Check-up $it", isMark = true, endAnchor = (it * width / 12 + 6).dp) }
            val labels = place(width, *candidates.toTypedArray(), inset = 4)
            assertTrue(labels.isNotEmpty() && labels.all { it.x >= 4.dp && it.x + it.width <= width.dp })
            assertTrue(labels.zipWithNext().all { (left, right) -> left.x + left.width + TimelineRowLabels.gap <= right.x })
        }
    }
}
