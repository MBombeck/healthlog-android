package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.screens.medications.ComplianceStatusPalette.Status
import dev.healthlog.android.stores.MedicationDetailStore.VerlaufGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The circles of the history: their colours, their signs and how many of them show. */
class VerlaufGlyphTrackTests {
    @Test
    fun `green, yellow and red, and a day without a dose in none of them`() {
        val colours = listOf(HLColor.statusOK, HLColor.statusWarn, HLColor.statusBad)
        assertEquals(3, colours.toSet().size)
        assertEquals(colours, listOf(VerlaufGlyph.onTime, VerlaufGlyph.late, VerlaufGlyph.missed).map { VerlaufGlyphTrack.statusColor(it) })
        assertFalse(VerlaufGlyphTrack.statusColor(VerlaufGlyph.noSchedule) in colours)
    }

    /** From `ComplianceHeatmapSectionTests`. */
    @Test
    fun `taken, partly and missed differ without their colour`() {
        val shapes = Status.entries.associateWith { ComplianceStatusPalette.symbol(it) }
        assertEquals(mapOf(Status.none to "minus", Status.taken to "circle.fill", Status.partial to "circle.dashed", Status.missed to "xmark.circle.fill"), shapes)
        assertEquals(setOf("circle.fill"), listOf(Status.taken, Status.partial, Status.missed).map { ComplianceStatusPalette.symbol(it, showsShape = false) }.toSet())
        assertEquals(
            listOf(Status.taken, Status.partial, Status.missed, Status.none),
            listOf(VerlaufGlyph.onTime, VerlaufGlyph.late, VerlaufGlyph.missed, VerlaufGlyph.noSchedule).map { ComplianceStatusPalette.status(it) },
        )
    }

    @Test
    fun `folded only the last seven days show, the oldest first`() {
        val tail = listOf(VerlaufGlyph.onTime, VerlaufGlyph.late, VerlaufGlyph.missed, VerlaufGlyph.onTime, VerlaufGlyph.late, VerlaufGlyph.missed, VerlaufGlyph.onTime)
        val glyphs = List(83) { VerlaufGlyph.missed } + tail
        assertEquals(tail, VerlaufGlyphTrack.visibleGlyphs(glyphs, isExpanded = false))
        assertEquals(90, VerlaufGlyphTrack.visibleGlyphs(glyphs, isExpanded = true).size)
        assertEquals(5, VerlaufGlyphTrack.visibleGlyphs(glyphs.take(5), isExpanded = false).size)
        assertFalse(VerlaufGlyphTrack.canExpand(glyphs.take(7)))
        assertTrue(VerlaufGlyphTrack.canExpand(glyphs.take(8)))
    }
}
