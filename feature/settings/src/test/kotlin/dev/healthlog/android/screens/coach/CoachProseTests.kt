package dev.healthlog.android.screens.coach

import dev.healthlog.android.screens.coach.CoachProse.Table
import dev.healthlog.android.screens.coach.CoachProse.Table.Alignment
import dev.healthlog.android.screens.coach.CoachProse.Words
import org.junit.Assert.assertEquals
import org.junit.Test

/** The tables in an answer of the coach, cut as the web app cuts them. */
class CoachProseTests {
    private val answer = """
        **Your week:**
        | Day | Sleep | |
        | --- | ---: | :-: |
        | Mon | 7.5 h | good |
        | Tue | 6.0 h | |
        Tuesday was short.
    """.trimIndent()

    @Test
    fun `words, table, words`() {
        val table = Table(
            header = listOf("Day", "Sleep", ""), alignments = listOf(Alignment.leading, Alignment.trailing, Alignment.center),
            rows = listOf(listOf("Mon", "7.5 h", "good"), listOf("Tue", "6.0 h", "")),
        )
        assertEquals(listOf(Words("**Your week:**"), table, Words("Tuesday was short.")), CoachProse.parts(answer))
    }

    @Test
    fun `a voice hears each value with its column`() {
        assertEquals("Your week:\nDay: Mon, Sleep: 7.5 h, good.\nDay: Tue, Sleep: 6.0 h.\nTuesday was short.", CoachProse.spoken(answer))
    }

    @Test
    fun `a bar alone makes no table`() {
        for (text in listOf("7 | 8", "a | b\nc | d", "| a | b |\n| --- |\n| 1 | 2 |", "First.\n\nSecond.")) assertEquals(listOf(Words(text)), CoachProse.parts(text))
    }

    @Test
    fun `nothing of an uneven row is lost`() {
        val rows = (CoachProse.parts("a | b\n--- | ---\n1\\|2 | 3 | 4\n5 |").single() as Table).rows
        assertEquals(listOf(listOf("1|2", "3, 4"), listOf("5", "")), rows)
    }

    @Test
    fun `a row that is still being written waits`() {
        val whole = answer.lines()
        assertEquals("the head alone is words", 1, CoachProse.parts(whole.take(3).joinToString("\n"), isArriving = true).size)
        val begun = CoachProse.parts(whole.take(4).joinToString("\n") + "\n| Tu", isArriving = true)
        assertEquals(1, (begun.last() as Table).rows.size)
        assertEquals("what is no row shows at once", Words("Tues"), CoachProse.parts(whole.take(4).joinToString("\n") + "\nTues", isArriving = true).last())
    }

    @Test
    fun `a table past the limit stays the text it is`() {
        val text = "| a |\n| - |\n" + List(101) { "| $it |" }.joinToString("\n")
        assertEquals(listOf(Words(text)), CoachProse.parts(text))
    }
}
