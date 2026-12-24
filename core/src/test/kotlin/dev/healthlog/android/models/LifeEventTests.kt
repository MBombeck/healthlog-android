package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `TimelineLifeEventsTests.swift`: the form of a life event. */
class LifeEventTests {
    private val stored = LifeEvent("e1", LifeEventCategory.work, startDate = "2026-05-01", endDate = "2026-08-01", precision = LifeEventPrecision.month, title = "New job", note = "far away")

    @Test
    fun `a day follows how exactly it is known`() {
        val draft = LifeEventDraft.of(day = "2026-05-17").settingEnd("2026-08-20")
        val month = draft.settingPrecision(LifeEventPrecision.month)
        assertEquals("2026-05-01" to "2026-08-01", month.start to month.end)
        val year = month.settingPrecision(LifeEventPrecision.year)
        assertEquals("2026-01-01" to "2026-01-01", year.start to year.end)
        assertEquals("2024-01-01", year.settingStart("2024-07-09").start)
    }

    @Test
    fun `it takes a title, a kind and an end that does not lie before the start`() {
        val draft = LifeEventDraft.of(day = "2026-05-17")
        assertNull(draft.settingTitle("  ").settingCategory(LifeEventCategory.home).createBody())
        assertNull(draft.settingTitle("Moved").createBody())
        val ready = draft.settingTitle(" Moved ").settingCategory(LifeEventCategory.home)
        assertFalse(ready.settingEnd("2026-05-16").canSave)
        val body = checkNotNull(ready.createBody())
        assertEquals("Moved", body.title)
        assertEquals(RecordPatchField.Unchanged, body.endDate)
        assertEquals(RecordPatchField.Unchanged, body.note)
    }

    @Test
    fun `an edit sends only what changed, and the three parts of a date together`() {
        val draft = LifeEventDraft.of(stored)
        assertTrue(checkNotNull(draft.patch(stored)).isEmpty)
        val renamed = checkNotNull(draft.settingTitle("Job").settingNote("").patch(stored))
        assertEquals(LifeEventWrite(title = "Job", note = RecordPatchField.Clear), renamed)
        val open = checkNotNull(draft.settingEnd(null).patch(stored))
        assertEquals(LifeEventWrite(precision = LifeEventPrecision.month, startDate = "2026-05-01", endDate = RecordPatchField.Clear), open)
    }

    @Test
    fun `an unreadable event is left out, one of a later kind stays without its kind`() {
        val list = hlJson.decodeFromString<LifeEventList>(
            """{"events":[{"id":"a","category":"TRAVEL","startDate":"2026-05-01","precision":"DAY","title":"Trip"},{"id":"b","startDate":"2026"},{"id":"c","category":"LOSS","startDate":"2025-01-01","precision":"WEEK","title":"x"}]}""",
        )
        assertEquals(listOf("a"), list.events.map { it.id })
        assertNull(list.events.single().category)
    }

    @Test
    fun `the years reach five ahead and hold the one of the event`() {
        assertEquals(2031, LifeEventDraft.lastYear(today = "2026-12-24"))
        val years = LifeEventDraft.years(including = 1870, today = "2026-12-24")
        assertEquals(2031, years.first())
        assertEquals(1870, years.last())
    }
}
