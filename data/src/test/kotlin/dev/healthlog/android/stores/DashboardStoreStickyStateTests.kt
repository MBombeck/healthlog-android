package dev.healthlog.android.stores

import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** From `DashboardStoreStickyStateTests.swift`: which state of a tile may follow which. The whole table instead of single cases. */
class DashboardStoreStickyStateTests {
    private fun ready(value: Double) = Instant.parse("2026-12-24T08:00:00Z").let { at ->
        Measurement(id = "m-$value", kind = MetricKind.weight, recordedAt = at, value = MeasurementValue.Scalar(value))
    }.let { MetricDataState.Ready(latest = it, samples = listOf(it)) }

    private val unknown = MetricDataState.Unknown
    private val loading = MetricDataState.Loading
    private val noData = MetricDataState.Empty(EmptyReason.NoData)
    private val outside = MetricDataState.Empty(EmptyReason.OutsideRange(latestAt = Instant.EPOCH))
    private val candidates = listOf(unknown, loading, noData, outside, ready(72.0))

    private fun accepted(from: MetricDataState): List<MetricDataState> = candidates.filter { DashboardStore.shouldAcceptTransition(from = from, to = it) }

    @Test
    fun `before the first answer everything counts`() {
        assertEquals(candidates, accepted(from = unknown))
        assertEquals(candidates, accepted(from = loading))
    }

    @Test
    fun `readings are followed only by readings`() = assertEquals(listOf(ready(72.0)), accepted(from = ready(71.0)))

    @Test
    fun `an older reading is not followed by nothing`() = assertEquals(listOf(outside, ready(72.0)), accepted(from = outside))

    @Test
    fun `nothing is followed by anything`() = assertEquals(candidates, accepted(from = noData))
}
