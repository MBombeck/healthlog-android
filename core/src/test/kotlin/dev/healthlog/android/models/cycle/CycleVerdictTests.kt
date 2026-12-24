package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.hlJson
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/CycleVerdictTests.swift. What the page says about it is in `CycleScreenModelTests`. */
class CycleVerdictTests {
    private val epoch = Instant.EPOCH

    private fun verdict(state: String, fields: String = ""): CycleVerdictDTO = hlJson.decodeFromString("""{"state":"$state"$fields,"fertileWindow":{"start":null,"end":null,"active":false}}""")

    private fun snapshot(verdict: CycleVerdictDTO) = CycleVerdictSnapshot(verdict = verdict, asOf = epoch)

    private fun CycleVerdictSnapshot.holdsAfter(days: Long) = isShowable(now = epoch.plusSeconds(days * 86_400))

    @Test
    fun inCycleHorizonIsItsOwnForecast() {
        val snapshot = snapshot(verdict("IN_CYCLE", ""","dayOfCycle":9,"cycleLength":28,"daysUntilNext":3"""))
        assertEquals(CycleVerdictSnapshot.Horizon.Days(3), snapshot.horizon)
        assertTrue(snapshot.holdsAfter(0))
        assertTrue(snapshot.holdsAfter(3))
        assertFalse(snapshot.holdsAfter(4))
    }

    @Test
    fun inCycleHorizonFallsBackToCycleRemainder() =
        assertEquals(CycleVerdictSnapshot.Horizon.Days(8), snapshot(verdict("IN_CYCLE", ""","dayOfCycle":20,"cycleLength":28""")).horizon)

    @Test
    fun inCycleWithoutAnyBoundExpiresImmediately() {
        val snapshot = snapshot(verdict("IN_CYCLE", ""","phase":"LUTEAL""""))
        assertEquals(CycleVerdictSnapshot.Horizon.Days(0), snapshot.horizon)
        assertTrue(snapshot.holdsAfter(0))
        assertFalse(snapshot.holdsAfter(1))
    }

    @Test
    fun openEndedStates() {
        for (state in listOf("OVERDUE", "INSUFFICIENT_DATA")) {
            assertEquals(CycleVerdictSnapshot.Horizon.OpenEnded, snapshot(verdict(state)).horizon)
            assertTrue(snapshot(verdict(state)).holdsAfter(400))
        }
    }

    @Test
    fun elapsedIsDurationBased() {
        val snapshot = snapshot(verdict("IN_CYCLE"))
        assertEquals(listOf(0, 0, 1, 0), listOf(0L, 86_399, 86_400, -86_400).map { snapshot.elapsedDays(now = epoch.plusSeconds(it)) })
    }

    @Test
    fun snapshotRoundTrips() {
        val snapshot = CycleVerdictSnapshot(verdict("OVERDUE", ""","overdueDays":7,"cycleLength":28"""), asOf = Instant.ofEpochSecond(1_800_000))
        val back = hlJson.decodeFromString<CycleVerdictSnapshot>(hlJson.encodeToString(snapshot))
        assertEquals(snapshot, back)
        assertEquals(7, back.verdict.overdueDays)
        assertEquals(CycleVerdictState.overdue, back.verdict.stateValue)
    }

    @Test
    fun unknownStateIsNotGuessed() {
        assertEquals("PREGNANT", verdict("PREGNANT").state)
        assertNull(verdict("PREGNANT").stateValue)
    }
}
