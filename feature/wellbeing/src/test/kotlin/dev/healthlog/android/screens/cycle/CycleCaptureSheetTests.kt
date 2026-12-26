package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.cycle.CycleCervicalMucus
import dev.healthlog.android.models.cycle.CycleCervixFirmness
import dev.healthlog.android.models.cycle.CycleCervixOpening
import dev.healthlog.android.models.cycle.CycleCervixPosition
import dev.healthlog.android.models.cycle.CycleContraceptiveKind
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CycleOvulationTest
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CycleTestResult
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.screens.WellbeingWorld
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/CycleCaptureSheetTests.swift. What saving asks of the server is in `CycleStartMergeV143Tests` and `WellbeingFlowTest`. */
class CycleCaptureSheetTests : WellbeingTest() {
    private val date = Instant.parse("2026-06-06T08:00:00Z")

    @Test
    fun buildsRepresentativeBody() {
        val write = CycleCaptureSheet.buildWrite(
            date = date, flow = CycleFlowLevel.medium, selectedSymptoms = setOf("headache", "cramps"), symptomSeverity = mapOf("cramps" to 3), hasBBT = true, bbt = 36.62,
            ovulationTest = CycleOvulationTest.positiveLHSurge, cervicalMucus = CycleCervicalMucus.eggWhite, sexualActivity = true, protectedSex = true, note = "  hi  ",
        )
        assertEquals("2026-06-06", write.date)
        assertEquals(CycleFlowLevel.medium, write.flow)
        assertEquals(36.62, write.basalBodyTempC ?: 0.0, 0.0)
        assertEquals(CycleOvulationTest.positiveLHSurge, write.ovulationTest)
        assertEquals(CycleCervicalMucus.eggWhite, write.cervicalMucus)
        assertEquals(true to true, write.sexualActivity to write.protectedSex)
        assertEquals("hi", write.note)
        assertEquals("MANUAL", write.source)
        assertEquals("cycle-manual:2026-06-06", write.externalId)
        assertEquals(listOf("cramps" to 3, "headache" to null), write.symptoms?.map { it.key to it.severity })
    }

    /** Changes are never lost to another day without a question. */
    @Test
    fun anotherDayAsksBeforeItTakesThePlaceOfWhatWasTyped() {
        val world = WellbeingWorld()
        val state = CycleCaptureSheetState(world.container.cycleStore, date)
        runBlocking { state.loadDay() }
        val nextDay = date.plusSeconds(86_400)
        state.onDate(nextDay)
        assertNull("nothing typed, nothing asked", state.dayLoad.pendingDay)
        assertEquals(nextDay, state.date)
        runBlocking { state.loadDay() }

        state.note = "Tired"
        state.onDate(date)
        assertEquals(date, state.dayLoad.pendingDay)
        assertEquals("the form keeps its day until somebody answers", nextDay to "Tired", state.date to state.note)
        state.show(date)
        runBlocking { state.loadDay() }
        assertEquals(date, state.date)
        assertFalse(state.isDirty)
        world.close()
    }

    /** What was not said is left out: not even a null goes over the wire. */
    @Test
    fun encodedBodySkipsNulls() {
        val write = CycleCaptureSheet.buildWrite(
            date = date, flow = CycleFlowLevel.none, selectedSymptoms = emptySet(), symptomSeverity = emptyMap(), hasBBT = false, bbt = 36.5, temperatureExcluded = true,
            ovulationTest = null, cervicalMucus = null, sexualActivity = false, protectedSex = true, note = "   ",
        )
        assertEquals(CycleFlowLevel.none, write.flow)
        assertNull("says something about a reading, so never without one", write.temperatureExcluded)
        assertNull(write.protectedSex)
        val json = hlJson.encodeToString(write)
        assertTrue(json, "\"flow\"" in json && "\"externalId\"" in json)
        for (field in listOf("basalBodyTempC", "temperatureExcluded", "note", "symptoms", "sexualActivity", "protectedSex")) assertFalse(field, "\"$field\"" in json)
    }

    @Test
    fun buildsTheRest() {
        val write = CycleCaptureSheet.buildWrite(
            date = date, flow = CycleFlowLevel.spotting, selectedSymptoms = setOf("libido_high", "diarrhea"), symptomSeverity = mapOf("diarrhea" to 4), hasBBT = true, bbt = 36.72,
            temperatureExcluded = true, ovulationTest = null, cervicalMucus = null, cervixPosition = CycleCervixPosition.high, cervixFirmness = CycleCervixFirmness.soft,
            cervixOpening = CycleCervixOpening.open, intermenstrualBleeding = true, pregnancyTest = CycleTestResult.negative, progesteroneTest = CycleTestResult.positive,
            contraceptive = CycleContraceptiveKind.none, sexualActivity = false, protectedSex = false, note = "",
        )
        assertEquals(true, write.intermenstrualBleeding)
        assertEquals(CycleTestResult.negative, write.pregnancyTest)
        assertEquals(CycleTestResult.positive, write.progesteroneTest)
        assertEquals("none is an answer, too", CycleContraceptiveKind.none, write.contraceptive)
        assertEquals(listOf("diarrhea", "libido_high"), write.symptoms?.map { it.key })
        assertEquals(true, write.temperatureExcluded)
        assertEquals(CycleCervixPosition.high, write.cervixPosition)
        assertEquals(CycleCervixFirmness.soft, write.cervixFirmness)
        assertEquals(CycleCervixOpening.open, write.cervixOpening)
    }

    @Test
    fun buildsPeriodRequest() {
        assertNull(CycleCaptureSheet.buildPeriodRequest(action = null, date = date))
        val start = CycleCaptureSheet.buildPeriodRequest(action = CyclePeriodAction.start, date = date)
        assertEquals("2026-06-06", start?.date)
        assertEquals("cycle-period:start:2026-06-06", start?.externalId)
    }
}
