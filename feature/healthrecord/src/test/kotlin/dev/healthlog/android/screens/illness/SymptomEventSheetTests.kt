package dev.healthlog.android.screens.illness

import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.models.SymptomPicks
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page of a symptom sends and says: the page's part of `SymptomBatchLogTests.swift`. */
class SymptomEventSheetTests : HealthRecordTest() {
    private val at: Instant = Instant.parse("2026-11-30T07:30:00Z")
    private val picks = SymptomPicks(picked = listOf("headache", "nausea", "dizzy"), intensities = mapOf("headache" to 7, "nausea" to 4, "dizzy" to 2))

    @Test
    fun `one request for each pick, in their order, with one time, note and link`() {
        val bodies = SymptomEventSheet.creates(picks, occurredAt = at, note = "  nach dem Aufstehen ", episodeId = "ep-a")
        assertEquals(listOf("headache" to 7, "nausea" to 4, "dizzy" to 2), bodies.map { it.definitionId to it.intensity })
        assertEquals(setOf(Triple("2026-11-30T07:30:00Z", "nach dem Aufstehen", "ep-a")), bodies.map { Triple(it.occurredAt, it.note, it.episodeId) }.toSet())
        assertEquals("a pick without an intensity is never sent", 3, SymptomEventSheet.creates(picks.toggle("cough", last = null), at, "", null).size)
    }

    @Test
    fun `after a refusal half way the page keeps the rest and says both`() {
        assertEquals(listOf("nausea", "dizzy"), picks.keepOnly(picks.picked - "headache").picked)
        val reason = SymptomEventSheet.message(HLError.Server(422, "symptoms.episode.notOpen", "refused"))
        assertEquals(localized("symptoms.error.episodeNotOpen"), reason)
        assertEquals("${localized("symptoms.save.partly %lld %lld", 1, 3)} $reason", SymptomEventSheet.partialMessage(saved = 1, total = 3, reason = reason))
        assertEquals("nothing saved, only the reason", "x", SymptomEventSheet.partialMessage(saved = 0, total = 3, reason = "x"))
        assertNull("leaving is no failure", SymptomEventSheet.message(HLError.Canceled))
    }

    @Test
    fun `leaving asks only when something would be lost`() {
        val initial = SymptomEventSheet.Draft(definitionId = null, intensity = null, occurredAt = at, episodeId = null, note = "")
        val changed = initial.copy(note = "x")
        assertEquals(HLSheetBar.CloseStep.leaves, HLSheetBar.closeStep(isDirty = initial != initial.copy(), isBusy = false))
        assertEquals(HLSheetBar.CloseStep.asksFirst, HLSheetBar.closeStep(isDirty = initial != changed, isBusy = false))
        assertEquals(HLSheetBar.CloseStep.locked, HLSheetBar.closeStep(isDirty = initial != changed, isBusy = true))
    }
}
