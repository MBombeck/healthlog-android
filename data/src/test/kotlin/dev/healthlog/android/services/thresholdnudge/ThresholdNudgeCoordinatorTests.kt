package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeEvaluator.Decision
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeEvaluator.SuppressReason
import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** From a reading that was just stored to the notice about it: once, and with the memory on the phone. */
class ThresholdNudgeCoordinatorTests {
    private fun lab(
        status: LabRangeStatus, value: Double? = 250.0, low: Double? = 70.0, high: Double? = 180.0,
    ) = LabResultDTO(
        id = "l", biomarkerId = "bm-1", panel = null, analyte = "Glucose", value = value, unit = "mg/dL", referenceLow = low, referenceHigh = high,
        takenAt = "2026-06-21T08:00:00Z", source = "MANUAL", hasNote = false, rangeStatus = status, createdAt = "", updatedAt = "",
    )

    private val said = mutableListOf<String>()
    private val defaults = InMemoryUserDefaults()

    private fun coordinator(isOptedIn: Boolean = true, escalated: Boolean = false) = ThresholdNudgeCoordinator(
        isOptedIn = { isOptedIn },
        serverHasEscalated = { escalated },
        isDebounced = { ThresholdNudgeDebounceStore.isDebounced(it, defaults = defaults) },
        recordNudge = { ThresholdNudgeDebounceStore.recordNudge(it, defaults = defaults) },
        clearDebounce = { ThresholdNudgeDebounceStore.clear(it, defaults = defaults) },
        schedule = { _, key -> said.add(key) },
    )

    @Test
    fun `a value that stays out is said once, one that was back in the range again`() {
        val coordinator = coordinator()
        coordinator.handleCreatedLab(lab(LabRangeStatus.above))
        assertEquals(Decision.Suppress(SuppressReason.debounced), coordinator.handleCreatedLab(lab(LabRangeStatus.above)))
        assertEquals(listOf("bm-1#above"), said)
        coordinator.handleCreatedLab(lab(LabRangeStatus.inRange, value = 100.0))
        assertEquals("nothing is said about that", 1, said.size)
        coordinator.handleCreatedLab(lab(LabRangeStatus.above))
        assertEquals(2, said.size)
    }

    @Test
    fun `nothing without the switch and nothing while the server holds back`() {
        coordinator(isOptedIn = false).handleCreatedLab(lab(LabRangeStatus.above))
        coordinator(escalated = true).handleCreatedLab(lab(LabRangeStatus.above))
        assertEquals(emptyList<String>(), said)
        assertFalse("a score that is not there holds nothing back", ThresholdNudgeCoordinator.serverHasEscalated(null))
    }
}
