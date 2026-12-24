package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.models.cycle.CycleCalendarResponse
import dev.healthlog.android.models.cycle.CycleCaptureDayContext
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleCalendarV139Tests.swift. */
class CycleCalendarV139Tests : WellbeingStoreTest() {
    private fun day(date: String, cycleDay: String, endable: Boolean?, isStart: Boolean = false, flow: String? = null): String {
        val newer = if (endable == null) "" else """"cycleDay":$cycleDay,"periodEndable":$endable,"""
        return """{"date":"$date","phase":null,"isPeriodLogged":${flow != null},"isCycleStart":$isStart,$newer"flow":${flow?.let { "\"$it\"" }},"confidence":0.3}"""
    }

    private val days = listOf(
        day("2026-01-25", "null", endable = false),
        day("2026-01-26", "1", endable = true, isStart = true, flow = "MEDIUM"),
        day("2026-01-28", "3", endable = true),
        day("2026-02-20", "26", endable = false),
    )

    private fun decode(days: List<String>): List<CalendarDayDTO> = hlJson.decodeFromString<CycleCalendarResponse>("""{"days":[${days.joinToString(",")}]}""").days

    @Test
    fun decodesV139Fields() {
        val read = decode(days)
        assertEquals(listOf(null, 1, 3, 26), read.map { it.cycleDay })
        assertEquals(listOf(false, true, true, false), read.map { it.periodEndable })
        // Nothing is invented for an older server, and one odd field costs neither the day nor the grid.
        val older = decode(listOf(day("2026-01-28", "3", endable = null))).single()
        assertNull(older.cycleDay)
        assertNull(older.periodEndable)
        val odd = decode(listOf(day("2026-01-28", "\"3\"", endable = true))).single()
        assertNull(odd.cycleDay)
        assertEquals(true, odd.periodEndable)
    }

    private fun context(date: String, days: List<CalendarDayDTO>) = CycleCaptureDayContext.of(date = date, days = days).let { it.cycleDay to it.offersPeriodEnd }

    /** A day of the past shows its own day of the cycle, and an end only where the server would take one. */
    @Test
    fun chosenDateCarriesItsOwnCycleDay() {
        val read = decode(days)
        assertEquals(3 to true, context("2026-01-28", read))
        assertEquals(26 to false, context("2026-02-20", read))
        assertEquals(null to false, context("2026-01-25", read))
        assertEquals(null to false, context("2025-06-01", read))
    }

    @Test
    fun olderServerKeepsEarlierBehaviour() {
        assertEquals(null to true, context("2026-01-28", decode(listOf(day("2026-01-28", "3", endable = null)))))
        assertEquals(null to true, context("2026-01-28", emptyList()))
    }

    private val start = CyclePeriodRequest(action = CyclePeriodAction.start, date = "2026-11-14", loggedAt = "2026-11-24T08:00:00Z", externalId = "cycle-period:start:2026-11-14")
    private val write = CycleDayLogWrite(date = "2026-11-14", flow = CycleFlowLevel.medium, loggedAt = "2026-11-24T08:00:00Z", source = "MANUAL", externalId = "cycle-manual:2026-11-14")

    private fun answer(dayLog: Answer) {
        var reads = 0
        server.answer = {
            when (it.url.encodedPath) {
                "/api/cycle/calendar" -> {
                    reads += 1
                    val moved = reads > 1
                    val grid = if (moved) {
                        listOf(day("2026-11-14", "1", endable = true, isStart = true, flow = "MEDIUM"), day("2026-11-17", "4", endable = true, flow = "MEDIUM"))
                    } else {
                        listOf(day("2026-11-14", "29", endable = false), day("2026-11-17", "1", endable = true, isStart = true, flow = "MEDIUM"))
                    }
                    Answer.data("""{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":2},"days":[${grid.joinToString(",")}]}""")
                }
                "/api/cycle/cycles" -> Answer.data("""{"cycles":[],"stats":null}""")
                "/api/cycle/profile" -> Answer.data("""{"goal":"GENERAL_HEALTH","cycleTrackingEnabled":true,"rawChartMode":false,"predictionEnabled":true,"secondarySymptom":"MUCUS"}""")
                "/api/cycle/period" -> Answer.data("""{"cycle":{"id":"cyc-1114","startDate":"2026-11-14","isPredicted":false},"dayLog":null}""")
                "/api/cycle/day-logs" -> dayLog
                else -> Answer(404)
            }
        }
    }

    /** The start is stored although the day after it was refused, so the calendar has to show it. */
    @Test
    fun storedStartRefetchesWhenDayLogFails() = onMain {
        answer(dayLog = Answer.refusal(422, "cycle.day-log.invalid"))
        val store = cycleStore()
        store.load()
        assertEquals("2026-11-17", store.calendar?.days?.first { it.isCycleStart }?.date)
        assertFalse(store.commitCapture(dayLog = write, period = start))
        assertNotNull(store.lastError)
        val asked = server.asked
        assertTrue("GET /api/cycle/calendar" in asked.drop(asked.indexOf("POST /api/cycle/period") + 1))
        assertEquals("2026-11-14", store.calendar?.days?.first { it.isCycleStart }?.date)
    }

    @Test
    fun storedStartRefetches() = onMain {
        answer(dayLog = Answer(201, """{"data":{"id":"dl-1","date":"2026-11-14","flow":"MEDIUM"},"error":null}"""))
        val store = cycleStore()
        store.load()
        assertTrue(store.commitCapture(dayLog = write, period = start))
        assertEquals(2, server.asked.count { it == "GET /api/cycle/calendar" })
        assertEquals(4, CycleCaptureDayContext.of(date = "2026-11-17", days = store.calendar?.days.orEmpty()).cycleDay)
    }

    /** Also for a day that is gone already. */
    @Test
    fun deleteOfTombstoneIsSuccess() = onMain {
        server.answer = { Answer(204) }
        val repo = cycleRepository()
        repeat(2) { repo.replayDeleteDayLog(id = "dl-0917", idempotencyKey = "idem-dl-0917") }
        assertEquals(List(2) { "DELETE /api/cycle/day-logs/dl-0917" }, server.asked)
    }
}
