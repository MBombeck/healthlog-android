package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/CycleFlowReconciliationTests.swift. */
class CycleFlowReconciliationTests {
    private val day = "2026-05-21"

    private fun calendarDay(date: String, phase: String?, flow: String? = null): CalendarDayDTO {
        fun quoted(text: String?) = text?.let { "\"$it\"" } ?: "null"
        return hlJson.decodeFromString(
            """{"date":"$date","phase":${quoted(phase)},"isPredictedPeriod":false,"isFertileWindow":false,"isPredictedOvulation":false,
                "isPeriodLogged":${flow != null},"flow":${quoted(flow)},"hasSymptoms":false,"confidence":0.5,"basalBodyTempC":null,"ovulationTest":null,"cervicalMucus":null}""",
        )
    }

    private val lutealStretch = List(20) { calendarDay(CyclePredictionEngine.addDays("2026-05-01", it), phase = "LUTEAL") }

    private fun asks(
        flow: CycleFlowLevel = CycleFlowLevel.medium,
        periodAction: CyclePeriodAction? = null,
        date: String = day,
        days: List<CalendarDayDTO> = lutealStretch,
        declined: Set<String> = emptySet(),
    ) = CycleFlowReconciliation.shouldAskPeriodStarted(flow = flow, periodAction = periodAction, date = date, days = days, declined = declined)

    @Test
    fun asksOnFlowWithoutPeriod() = assertTrue(asks())

    @Test
    fun bleedingLevels() {
        val asking = CycleFlowLevel.entries.filter { asks(flow = it) }
        assertEquals(listOf(CycleFlowLevel.spotting, CycleFlowLevel.light, CycleFlowLevel.medium, CycleFlowLevel.heavy).toSet(), asking.toSet())
    }

    @Test
    fun exactlyOnePromptPerRun() {
        var calendar = lutealStretch
        val prompts = (0 until 5).count { index ->
            val date = CyclePredictionEngine.addDays(day, index)
            asks(date = date, days = calendar).also { calendar = calendar + calendarDay(date, phase = null, flow = "MEDIUM") }
        }
        assertEquals(1, prompts)
    }

    @Test
    fun declinedIsNotReasked() = assertFalse(asks(declined = setOf(day)))

    @Test
    fun explicitPeriodChoiceSkipsPrompt() {
        for (action in listOf(CyclePeriodAction.start, CyclePeriodAction.end)) assertFalse(asks(periodAction = action))
    }

    @Test
    fun menstrualDayNeedsNoPrompt() = assertFalse(asks(days = listOf(calendarDay(day, phase = "MENSTRUAL", flow = "MEDIUM"))))

    @Test
    fun emptyCalendarAsks() = assertTrue(asks(flow = CycleFlowLevel.light, days = emptyList()))
}
