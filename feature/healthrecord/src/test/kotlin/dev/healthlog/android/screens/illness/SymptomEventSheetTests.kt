package dev.healthlog.android.screens.illness

import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.SymptomPicks
import dev.healthlog.android.models.SymptomRecentUse
import dev.healthlog.android.models.SymptomUsage
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page of a symptom offers, sends and says: `SymptomUsageTests.swift` and the page's part of `SymptomBatchLogTests.swift`. */
class SymptomEventSheetTests : HealthRecordTest() {
    private val at: Instant = Instant.parse("2026-11-30T07:30:00Z")
    private val picks = SymptomPicks(picked = listOf("headache", "nausea", "dizzy"), intensities = mapOf("headache" to 7, "nausea" to 4, "dizzy" to 2))

    private fun definition(id: String, count: Int?, last: String? = null) =
        SymptomDefinition(id = id, label = id, recent = count?.let { SymptomRecentUse(count30d = it, lastOccurredAt = last) })

    private fun event(id: String, definitionId: String, intensity: Int) =
        SymptomEvent(id = id, definitionId = definitionId, occurredAt = "2026-11-20T08:00:00Z", intensity = intensity, note = null, episodeId = null)

    @Test
    fun `most used in thirty days first, the later one ahead on a tie, unused in the order of the server`() {
        val list = listOf(
            definition("unusedA", 0), definition("twiceOld", 2, "2026-11-01T08:00:00Z"), definition("noSummary", null), definition("five", 5, "2026-10-30T08:00:00Z"),
            definition("twiceNew", 2, "2026-11-19T08:00:00Z"), definition("unusedB", 0, "2026-08-01T08:00:00Z"),
        )
        assertEquals(listOf("five", "twiceNew", "twiceOld", "unusedA", "noSummary", "unusedB"), SymptomUsage.orderedByUse(list).map { it.id })
        val older = listOf("c", "a", "b").map { definition(it, null) }
        assertEquals("an older server keeps its order", listOf("c", "a", "b"), SymptomUsage.orderedByUse(older).map { it.id })
    }

    @Test
    fun `the last intensity is that of the newest`() {
        val events = listOf(event("e3", "cough", 6), event("e2", "cough", 2), event("e1", "headache", 4))
        assertEquals(mapOf("cough" to 6, "headache" to 4), SymptomUsage.latestIntensities(events))
    }

    @Test
    fun `a pick begins on its last intensity, and what the person sets stays`() {
        val first = SymptomPicks().toggle("cough", last = 6)
        assertEquals(6, first.intensities["cough"])
        assertTrue(first.holdsPreset && first.isComplete)
        val set = first.setIntensity("cough", 3)
        assertFalse("it is the person's own now", set.holdsPreset)
        assertEquals(3, set.toggle("cough", last = 6).toggle("cough", last = 6).intensities["cough"])
        val open = set.toggle("nausea", last = null)
        assertFalse("one without an intensity cannot be sent", open.isComplete)
        val drafted = SymptomPicks(draft = 5).toggle("cough", last = 6)
        assertEquals("an intensity chosen before the symptom counts", 5, drafted.intensities["cough"])
    }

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
        assertFalse(SymptomEventSheet.holdsBack(initial, initial, isWorking = false))
        assertEquals(HLSheetBar.CloseStep.asksFirst, SymptomEventSheet.backStep(initial, changed, isWorking = false))
        assertEquals(HLSheetBar.CloseStep.locked, SymptomEventSheet.backStep(initial, changed, isWorking = true))
    }
}
