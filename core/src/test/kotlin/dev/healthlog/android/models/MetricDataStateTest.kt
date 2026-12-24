package dev.healthlog.android.models

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Two readings of the same moment: Swift's `max(by:)` keeps the first of equal ones, in the order of the server. */
class MetricDataStateTest {
    private val at = Instant.parse("2026-12-24T08:00:00Z")

    private fun reading(id: String, at: Instant = this.at) = Measurement(id = id, kind = MetricKind.weight, recordedAt = at, value = MeasurementValue.Scalar(80.0))

    private val page = listOf(reading("first"), reading("second"), reading("older", at = at.minusSeconds(60)))

    @Test
    fun `the first of two of the same moment is the newest`() {
        val state = MetricDataState.derive(allSamples = page, inRange = page, sourceFilterApplied = false)
        assertEquals("first", state.latestMeasurement?.id)
        assertEquals("first", Measurement.latestNamedReading(`in` = page)?.id)
    }

    @Test
    fun `without a reading in the window the newest of all says when it was`() {
        val state = MetricDataState.derive(allSamples = page, inRange = emptyList(), sourceFilterApplied = false)
        assertEquals(MetricDataState.Empty(EmptyReason.OutsideRange(latestAt = at)), state)
    }
}
