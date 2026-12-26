package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeEvaluator.Decision
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeEvaluator.SuppressReason
import dev.healthlog.android.util.InMemoryUserDefaults
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a reading out of its range is said: only on the server's word, only when asked for, and once. */
class ThresholdNudgeTests {
    private fun lab(
        status: LabRangeStatus, value: Double? = 250.0, low: Double? = 70.0, high: Double? = 180.0, marker: String? = "bm-1", analyte: String = "Glucose",
    ) = LabResultDTO(
        id = "l", biomarkerId = marker, panel = null, analyte = analyte, value = value, unit = "mg/dL", referenceLow = low, referenceHigh = high,
        takenAt = "2026-06-21T08:00:00Z", source = "MANUAL", hasNote = false, rangeStatus = status, createdAt = "", updatedAt = "",
    )

    private fun decision(lab: LabResultDTO, isOptedIn: Boolean = true, escalated: Boolean = false, already: Boolean = false) =
        ThresholdNudgeEvaluator.evaluate(lab, isOptedIn, escalated, already)

    // MARK: - The decision

    @Test
    fun `no range of the app's own`() {
        assertEquals(Decision.Suppress(SuppressReason.inRange), decision(lab(LabRangeStatus.inRange)))
        assertEquals(Decision.Suppress(SuppressReason.noRange), decision(lab(LabRangeStatus.unknown, low = null, high = null)))
        assertEquals(Decision.Suppress(SuppressReason.noRange), decision(lab(LabRangeStatus.above, high = null)))
        assertEquals(Decision.Suppress(SuppressReason.noRange), decision(lab(LabRangeStatus.below, low = null)))
        assertEquals("a reading in words", Decision.Suppress(SuppressReason.noRange), decision(lab(LabRangeStatus.above, value = null)))
    }

    @Test
    fun `out of the range on either side is said, unless something holds it back`() {
        for (status in listOf(LabRangeStatus.above, LabRangeStatus.below)) {
            assertTrue(decision(lab(status)) is Decision.Nudge)
            assertEquals(Decision.Suppress(SuppressReason.optedOut), decision(lab(status), isOptedIn = false))
            assertEquals(Decision.Suppress(SuppressReason.serverEscalated), decision(lab(status), escalated = true))
            assertEquals(Decision.Suppress(SuppressReason.debounced), decision(lab(status), already = true))
        }
    }

    @Test
    fun `the other side of the range is something new`() {
        val above = ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.above))
        assertEquals("bm-1#above", above)
        assertNotEquals(above, ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.below)))
        assertEquals("glucose#above", ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.above, marker = null)))
        assertNull(ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.inRange)))
        assertNull(ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.unknown)))
        assertNull(ThresholdNudgeEvaluator.debounceKey(lab(LabRangeStatus.above, marker = null, analyte = "")))
    }

    private val defaults = InMemoryUserDefaults()

    // MARK: - What is kept on the phone

    @Test
    fun `off until somebody turns it on`() {
        assertFalse(ThresholdNudgePrefStore.isEnabled(defaults))
        ThresholdNudgePrefStore.setEnabled(true, defaults)
        assertTrue(ThresholdNudgePrefStore.isEnabled(defaults))
        ThresholdNudgePrefStore.setEnabled(false, defaults)
        assertFalse(ThresholdNudgePrefStore.isEnabled(defaults))
    }

    @Test
    fun `a day of rest for each marker, and all forgotten with the account`() {
        val now = Instant.ofEpochSecond(1_000_000)
        val key = "freies t3 im serum#above"
        fun isDebounced(seconds: Long) = ThresholdNudgeDebounceStore.isDebounced(key, now.plusSeconds(seconds), defaults = defaults)
        assertFalse(isDebounced(0))
        ThresholdNudgeDebounceStore.recordNudge(key, now, defaults = defaults)
        assertTrue(isDebounced(3_600))
        assertFalse(isDebounced(25 * 3_600))
        ThresholdNudgeDebounceStore.recordNudge("b#below", now.plusSeconds(25 * 3_600), defaults = defaults)
        assertFalse("what is over is dropped", isDebounced(60))
        ThresholdNudgeDebounceStore.recordNudge(key, now, defaults = defaults)
        ThresholdNudgeDebounceStore.clear(key, defaults)
        assertFalse(isDebounced(60))
        ThresholdNudgeDebounceStore.clearAll(defaults)
        assertFalse(ThresholdNudgeDebounceStore.isDebounced("b#below", now.plusSeconds(25 * 3_600), defaults = defaults))
    }
}
