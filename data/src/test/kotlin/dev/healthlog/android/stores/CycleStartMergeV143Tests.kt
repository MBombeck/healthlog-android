package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleDeleteOutcome
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodOutcome
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CycleRestoredStart
import dev.healthlog.android.models.cycle.CycleStartNotice
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.util.hlJson
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleStartMergeV143Tests.swift: a start the server folded into another one, or gave back, is said. */
class CycleStartMergeV143Tests : WellbeingStoreTest() {
    private val start = CyclePeriodRequest(CyclePeriodAction.start, date = "2026-09-14", loggedAt = "2026-10-16T08:00:00Z", externalId = "cycle-period:start:2026-09-14")
    private val day = CycleDayLogWrite(date = "2026-09-14", flow = CycleFlowLevel.medium, loggedAt = "2026-10-16T08:00:00Z")
    private val merged = """{"cycle":{"id":"c1","startDate":"2026-09-14"},"dayLog":null,"absorbed":{"cycleId":"c2","startDate":"2026-09-17"}}"""
    private val restored = """[{"cycleId":"c2","startDate":"2026-09-17"}]"""

    private fun answerWrites(period: String = """{"cycle":{"id":"c1","startDate":"2026-09-14"},"dayLog":null}""", restored: String? = null) = answerCycle { _, path ->
        when (path) {
            "/api/cycle/period" -> Answer.data(period)
            "/api/cycle/day-logs", "/api/cycle/day-logs/d1" -> Answer.data("""{"id":"d1","date":"2026-09-14"${restored?.let { ""","restored":$it""" }.orEmpty()}}""")
            else -> Answer(404)
        }
    }

    @Test
    fun mergeSentence() = onMain {
        answerWrites(period = merged)
        val store = cycleStore()
        assertTrue(store.commitCapture(dayLog = day, period = start))
        assertEquals(CycleStartNotice(CycleStartNotice.Kind.Merged(absorbed = "2026-09-17", into = "2026-09-14")), store.startNotice)
        // The period first, then the day, and the calendar is read again.
        assertEquals(listOf("POST /api/cycle/period", "POST /api/cycle/day-logs"), server.asked.take(2))
        assertTrue("GET /api/cycle/calendar" in server.asked.drop(2))
        store.dismissStartNotice()
        assertNull(store.startNotice)
    }

    /** iOS 1.7 calls a changed day lost while it waits, and a new one saved. */
    @Test
    fun aChangedDayWithoutAServerIsSavedAndWaits() = onMain {
        answerCycle { _, _ -> Answer(503) }
        val store = cycleStore()
        assertTrue(store.commitCapture(dayLog = day, period = null, existingID = "d1", patch = CycleDayLogPatch(flow = RecordPatchField.Set(CycleFlowLevel.light))))
        assertNull(store.lastError)
        assertEquals(listOf(OutboxKind.updateCycleDayLog), world.outbox.snapshot().map { it.kind })
    }

    @Test
    fun olderServerSilent() = onMain {
        answerWrites()
        val store = cycleStore()
        assertTrue(store.setPeriod(start))
        assertNull(store.startNotice)
    }

    @Test
    fun restoreOnPatch() = onMain {
        answerWrites(restored = restored)
        val store = cycleStore()
        assertTrue(store.commitCapture(dayLog = day, period = null, existingID = "d1", patch = CycleDayLogPatch(flow = RecordPatchField.Clear)))
        assertEquals(CycleStartNotice(CycleStartNotice.Kind.Restored(listOf("2026-09-17"))), store.startNotice)
        assertFalse("POST /api/cycle/period" in server.asked)
    }

    @Test
    fun deleteAsksForTheOutcome() = onMain {
        server.answer = { Answer.data("""{"removedCycleId":"c1","restored":$restored}""") }
        cycleRepository().replayDeleteDayLog(id = "d1", idempotencyKey = "key-1")
        assertEquals("return=representation", server.requests.single().headers["Prefer"])
        // An older server answers with nothing, which is no failure either.
        server.answer = { Answer(204) }
        cycleRepository().replayDeleteDayLog(id = "d1", idempotencyKey = "key-1")
    }

    @Test
    fun tolerantDecoding() {
        for (nothing in listOf("", "<html>", """{"data":null,"error":null}""")) assertEquals(CycleDeleteOutcome.unchanged, CycleDeleteOutcome.decode(nothing.toByteArray()))
        val partial = CycleDeleteOutcome.decode("""{"data":{"removedCycleId":null,"restored":[{"cycleId":"c"},{"cycleId":"d","startDate":"2026-09-20"}]},"error":null}""".toByteArray())
        assertEquals(listOf(CycleRestoredStart("d", "2026-09-20")), partial.restored)
        val odd = hlJson.decodeFromString<CyclePeriodOutcome>("""{"absorbed":"yes","cycle":{"startDate":"2026-09-14"}}""")
        assertNull(odd.absorbed)
        assertEquals("2026-09-14", odd.startDate)
    }

    @Test
    fun sentence() {
        val words = CycleStartNotice(CycleStartNotice.Kind.Merged(absorbed = "2026-09-17", into = "2026-09-14")).sentence(Locale.UK)
        assertTrue(words, "17" in words && "14" in words && "16" !in words)
        val several = CycleStartNotice.restored(listOf(CycleRestoredStart("b", "2026-09-20"), CycleRestoredStart("a", "2026-09-17"), CycleRestoredStart("a2", "2026-09-17")))
        assertEquals(CycleStartNotice.Kind.Restored(listOf("2026-09-17", "2026-09-20")), several?.kind)
        assertNull(CycleStartNotice.restored(emptyList()))
        assertNull(CycleStartNotice.merged(CyclePeriodOutcome(), requestedDate = "2026-09-14"))
    }
}
