package dev.healthlog.android.screens.cycle

import androidx.compose.ui.Alignment
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLCycleRing
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from CycleScreenModelTests.swift and, for the texts and arcs of a period that is late, from CycleVerdictTests.swift. */
class CycleScreenModelTests : WellbeingTest() {
    private fun verdict(json: String): CycleVerdictDTO = hlJson.decodeFromString(json)

    private fun inCycle(daysUntilNext: Int? = 20) = verdict(
        """{"state":"IN_CYCLE","dayOfCycle":9,"cycleLength":28,"phase":"FOLLICULAR",
            "spans":[{"phase":"MENSTRUAL","fraction":0.17857142857142858},{"phase":"FOLLICULAR","fraction":0.2857142857142857},
                     {"phase":"OVULATORY","fraction":0.07142857142857142},{"phase":"LUTEAL","fraction":0.4642857142857143}],
            "cycleStartDate":"2026-06-01","overdueDays":null,"daysUntilNext":$daysUntilNext,"fertileWindow":{"start":"2026-06-09","end":"2026-06-15","active":true}}""",
    )

    private fun overdue(days: Int? = 12, start: String? = "2026-05-01") = verdict(
        """{"state":"OVERDUE","dayOfCycle":null,"cycleLength":28,"phase":null,
            "spans":[{"phase":"MENSTRUAL","fraction":0.17857142857142858},{"phase":"FOLLICULAR","fraction":0.25},
                     {"phase":"OVULATORY","fraction":0.07142857142857142},{"phase":"LUTEAL","fraction":0.5}],
            "cycleStartDate":${start?.let { "\"$it\"" }},"overdueDays":$days,"daysUntilNext":null,"fertileWindow":{"start":null,"end":null,"active":false}}""",
    )

    private val insufficient = verdict(
        """{"state":"INSUFFICIENT_DATA","dayOfCycle":null,"cycleLength":null,"phase":null,"spans":[],"cycleStartDate":null,"overdueDays":null,"daysUntilNext":null,
            "fertileWindow":{"start":null,"end":null,"active":false}}""",
    )

    private val prediction: CyclePredictionDTO = hlJson.decodeFromString(
        """{"method":"CALENDAR","nextPeriodStart":"2026-06-29","nextPeriodStartLow":"2026-06-27","nextPeriodStartHigh":"2026-07-01","fertileWindowStart":"2026-06-09",
            "fertileWindowEnd":"2026-06-15","predictedOvulation":"2026-06-14","ovulationConfirmed":false,"confidence":0.74,"cyclesObserved":4,"stillLearning":false,"disclaimer":"x"}""",
    )

    private fun ring(verdict: CycleVerdictDTO, prediction: CyclePredictionDTO? = this.prediction, suppressFertility: Boolean = false) =
        CycleScreenModel.ringModel(verdict = verdict, prediction = prediction, centerTitle = "T", centerSubtitle = "S", suppressFertility = suppressFertility)

    @Test
    fun ringModelMapping() {
        val model = checkNotNull(ring(inCycle()))
        assertEquals(28, model.cycleLengthDays)
        assertEquals(9, model.dayOfCycle)
        assertTrue(model.showsDayMarker)
        assertEquals(
            listOf(
                CyclePhasePalette.Phase.menstrual to 1..5, CyclePhasePalette.Phase.follicular to 6..13,
                CyclePhasePalette.Phase.ovulatory to 14..15, CyclePhasePalette.Phase.luteal to 16..28,
            ),
            model.segments.map { it.phase to it.dayRange },
        )
        assertEquals(9..15, model.fertileWindow)
        assertEquals(14, model.predictedOvulationDay)
    }

    @Test
    fun insufficientDrawsNothing() = assertNull(ring(insufficient))

    @Test
    fun ringSuppressesFertilityWhileLearning() {
        val model = checkNotNull(ring(inCycle(), suppressFertility = true))
        assertNull(model.fertileWindow)
        assertNull(model.predictedOvulationDay)
        assertEquals(4, model.segments.size)
    }

    @Test
    fun phaseArcProportions() {
        val model = checkNotNull(ring(inCycle()))
        val ends = model.segments.map { HLCycleRing.dayRangeToArc(it.dayRange, cycleLength = 28) }
        listOf(0.0 to 5.0 / 28, 5.0 / 28 to 13.0 / 28, 13.0 / 28 to 15.0 / 28, 15.0 / 28 to 1.0).zip(ends) { wanted, arc ->
            assertEquals(wanted.first, arc.first, 0.0001)
            assertEquals(wanted.second, arc.second, 0.0001)
        }
    }

    @Test
    fun spansTileExactly() {
        for (length in listOf(7, 21, 28, 29, 33, 45)) {
            val arcs = CycleScreenModel.segments(inCycle().spans, cycleLength = length)
            assertEquals(1, arcs.first().dayRange.first)
            assertEquals(length, arcs.last().dayRange.last)
            arcs.zipWithNext { previous, next -> assertEquals("$length", previous.dayRange.last + 1, next.dayRange.first) }
        }
    }

    @Test
    fun phaseFromVerdict() {
        assertEquals(CyclePhasePalette.Phase.follicular, CycleScreenModel.phase(inCycle()))
        assertNull(CycleScreenModel.phase(overdue()))
        assertNull(CycleScreenModel.phase(insufficient))
        assertNull(CycleScreenModel.phase(null))
        // A state of a later server is no phase.
        val future = inCycle().copy(state = "PREGNANT", phase = null)
        assertNull(future.stateValue)
        assertNull(CycleScreenModel.phase(future))
    }

    @Test
    fun explainerCopyDistinct() {
        val phases = CyclePhasePalette.Phase.entries
        assertEquals(phases.size, phases.map { localized(CyclePhaseExplainer.bodyKey(`for` = it)) }.toSet().size)
    }

    @Test
    fun menstrualHighlightBottomAnchored() {
        assertEquals(Alignment.BottomCenter, CyclePhaseExplainer.contentAlignment(`for` = CyclePhasePalette.Phase.menstrual))
        for (phase in CyclePhasePalette.Phase.entries - CyclePhasePalette.Phase.menstrual) assertEquals(Alignment.Center, CyclePhaseExplainer.contentAlignment(`for` = phase))
    }

    @Test
    fun countdownFromVerdict() {
        assertTrue("5" in CycleScreenModel.centerTitle(verdict = inCycle(5), hasPrediction = true))
        assertEquals(localized("cycle.home.center.dueToday"), CycleScreenModel.centerTitle(verdict = inCycle(0), hasPrediction = true))
        assertEquals(localized("cycle.home.center.dueWindow"), CycleScreenModel.centerTitle(verdict = inCycle(null), hasPrediction = true))
        assertEquals(localized("cycle.home.center.learning.title"), CycleScreenModel.centerTitle(verdict = inCycle(null), hasPrediction = false))
    }

    @Test
    fun overdueDrawsRingWithoutMarker() {
        val model = checkNotNull(ring(overdue(), prediction = null))
        assertEquals(28, model.cycleLengthDays)
        assertEquals(4, model.segments.size)
        assertFalse(model.showsDayMarker)
        assertNull(model.fertileWindow)
        assertNull(model.predictedOvulationDay)
    }

    @Test
    fun overdueCentreNamesItsNumber() {
        val title = CycleScreenModel.centerTitle(verdict = overdue(12), hasPrediction = true)
        assertTrue("12" in title)
        // Never the day of a cycle that has outrun itself.
        assertNotEquals(localized("cycle.home.center.cycleDay", 12), title)
        assertNotEquals(localized("cycle.home.center.cycleDay", 12), CycleScreenModel.centerSubtitle(verdict = overdue(12)))
        assertNotNull(CycleScreenModel.centerSubtitle(verdict = overdue(12)).takeIf { it.isNotEmpty() })
    }

    @Test
    fun overdueWithoutCountDegradesHonestly() {
        val missing = overdue(days = null, start = null)
        assertEquals(localized("cycle.home.center.late.title"), CycleScreenModel.centerTitle(verdict = missing, hasPrediction = true))
        assertEquals(localized("cycle.home.center.overdue.subtitle.noStart"), CycleScreenModel.centerSubtitle(verdict = missing))
    }
}
