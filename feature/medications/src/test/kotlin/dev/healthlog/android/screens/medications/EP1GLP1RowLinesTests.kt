package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.screens.glp1.PenInventoryView
import dev.healthlog.android.screens.glp1.SideEffectsLogbookSection
import dev.healthlog.android.testing.AppWords
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The lines of the pens and the marks of the side effects. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EP1GLP1RowLinesTests {
    @get:Rule
    val words = AppWords()

    private val day = Instant.parse("2026-09-21T12:00:00Z")
    private fun lines(manufacturer: String, strength: String, notes: String? = null) = PenInventoryView.rowLines(manufacturer, strength, day, notes)

    @Test
    fun `a pen has its brand as title, and one line below`() {
        val (title, detail) = lines("Pen A", "1 mg", "Fridge\ndoor")
        assertEquals("Pen A", title)
        assertTrue("$detail", checkNotNull(detail).startsWith("1 mg, ") && "2026" in detail && detail.endsWith(", Fridge door"))
    }

    @Test
    fun `a pen without a brand has its strength as title, never an empty one`() {
        val (title, detail) = lines("", "2.4 mg")
        assertEquals("2.4 mg", title)
        assertTrue("the strength is said once", "2.4" !in checkNotNull(detail))
    }

    @Test
    fun `the tone rises with the severity, an unknown one has no mark`() {
        val tones = mapOf(1 to HLBadge.Tone.info, 2 to HLBadge.Tone.info, 3 to HLBadge.Tone.warning, 4 to HLBadge.Tone.critical, 5 to HLBadge.Tone.critical)
        for ((severity, tone) in tones) {
            assertEquals(HLRowStatus(SideEffectsLogbookSection.severityLabel(severity), tone = tone), SideEffectsLogbookSection.severityStatus(severity))
        }
        assertNull(SideEffectsLogbookSection.severityStatus(0))
    }
}
