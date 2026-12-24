package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Models/MoodRelationsDTODecodeTests.swift. What the store makes of it is in `WellbeingReplayTest`. */
class MoodRelationsDTODecodeTests {
    private fun decode(json: String) = hlJson.decodeFromString<MoodRelationsResponse>(json)

    private val payload = """{
        "summary": {"points": 42, "mean": 3.6}, "distribution": [{"score": 1, "count": 2}], "stability": {"score": 72, "band": "steady"},
        "tagInfluence": {
          "flat": [{"tag": "deadline", "labelKey": null, "categoryKey": null, "icon": null, "withDays": 6, "withoutDays": 40, "withAvg": 2.6, "withoutAvg": 3.7,
                    "delta": -1.1, "pValue": 0.03, "confidence": "medium"}],
          "structured": [{"tag": "worked_out", "labelKey": "mood.tag.workedOut", "categoryKey": "health", "icon": "Dumbbell", "withDays": 14, "withoutDays": 32,
                          "withAvg": 4.5, "withoutAvg": 2.5, "delta": 2.0, "pValue": 0.001, "confidence": "high"}]},
        "betterDays": [
          {"source": "tag", "key": "worked_out", "labelKey": "mood.tag.workedOut", "categoryKey": "health", "icon": "Dumbbell", "direction": "up", "n": 14, "confidence": "high", "delta": 2.0, "r": null},
          {"source": "metric", "key": "sleep", "labelKey": null, "categoryKey": null, "icon": null, "direction": "up", "n": 41, "confidence": "medium", "delta": null, "r": 0.34}],
        "factorCrosstab": [{"factor": "factor_work", "labelKey": "mood.tag.factorWork", "categoryKey": "factors", "icon": "Briefcase", "inverse": false, "metricKey": "sleepDuration",
          "display": "hours", "mode": "sameDay", "lowDays": 9, "highDays": 12, "lowAvg": 6.2, "highAvg": 7.4, "delta": -1.2, "pValue": 0.02, "qValue": 0.04, "confidence": "medium"}]}"""

    @Test
    fun decodesRelationsSlices() {
        val answer = decode(payload)
        val workedOut = answer.tagInfluence.structured.single()
        assertEquals("mood.tag.workedOut", workedOut.labelKey)
        assertEquals(14, workedOut.minGroupDays)
        assertEquals(MoodConfidence.high, workedOut.confidence)
        assertTrue(workedOut.isPositive)
        val deadline = answer.tagInfluence.flat.single()
        assertNull(deadline.labelKey)
        assertFalse(deadline.isPositive)
        assertEquals(listOf("tag:worked_out", "metric:sleep"), answer.betterDays.map { it.id })
        assertEquals(0.34, answer.betterDays[1].r)
        assertNull(answer.betterDays[1].delta)
    }

    @Test
    fun decodesFactorCrosstab() {
        val work = decode(payload).factorCrosstab.single()
        assertEquals("sleepDuration" to "hours", work.metricKey to work.display)
        assertEquals(9, work.minGroupDays)
        assertEquals(-1.2, work.delta, 0.0)
        assertFalse(work.inverse)
    }

    @Test
    fun olderServersLeaveSlicesOut() {
        assertTrue(decode("""{"tagInfluence": {"flat": [], "structured": []}, "betterDays": []}""").factorCrosstab.isEmpty())
        assertTrue(decode("""{"summary": {"points": 0}, "tags": []}""").isEmpty)
    }

    /** A word the server adds later costs nobody the list. */
    @Test
    fun unknownWords() {
        val answer = decode(
            """{"tagInfluence": {"flat": [{"tag": "x", "withDays": 6, "withoutDays": 7, "withAvg": 3, "withoutAvg": 3.5, "delta": -0.5, "pValue": 0.2, "confidence": "experimental"}], "structured": []},
                "betterDays": [{"source": "future", "key": "z", "direction": "sideways", "n": 9, "confidence": "low"}]}""",
        )
        assertEquals(MoodConfidence.low, answer.tagInfluence.flat.single().confidence)
        assertEquals(BetterDayFactor.Source.unknown to BetterDayFactor.Direction.unknown, answer.betterDays.single().let { it.source to it.direction })
    }
}
