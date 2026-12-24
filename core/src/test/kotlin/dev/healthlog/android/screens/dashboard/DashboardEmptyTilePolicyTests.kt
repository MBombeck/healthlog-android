package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `DashboardEmptyTilePolicyTests.swift`, and the placeholders beside the tiles of the server. */
class DashboardEmptyTilePolicyTests {
    private val settled = Instant.ofEpochSecond(1_700_000_000)
    private val sample = Measurement(id = "m1", kind = MetricKind.bodyFat, recordedAt = settled, value = MeasurementValue.Scalar(22.0))
    private val ready = MetricDataState.Ready(latest = sample, samples = listOf(sample))
    private val noData = MetricDataState.Empty(EmptyReason.NoData)

    private fun metric(latestValue: Double? = null, sparkline: List<Double> = emptyList(), id: String = "test-bodyFat") = DashboardMetric(
        id = id, kind = MetricKind.bodyFat, title = "bodyFat", latestValue = latestValue, secondaryValue = null, unit = "%",
        trend = TrendIndicator.unknown, sparkline = sparkline, updatedAt = null,
    )

    private fun hides(metric: DashboardMetric = metric(), state: MetricDataState?, settledAt: Instant? = settled, after: Double = 60.0): Boolean =
        DashboardEmptyTilePolicy.shouldAutoHide(
            metric, listOfNotNull(state?.let { MetricKind.bodyFat to it }).toMap(), fanOutSettledAt = settledAt, now = settled.addingTimeInterval(after),
        )

    @Test
    fun `without the moment of the last answer nothing goes`() {
        for (state in listOf(noData, MetricDataState.Unknown, MetricDataState.Loading, ready)) {
            assertFalse(DashboardEmptyTilePolicy.shouldAutoHide(metric(), mapOf(MetricKind.bodyFat to state)))
            assertFalse(hides(state = state, settledAt = null))
        }
        assertFalse(DashboardEmptyTilePolicy.shouldAutoHide(metric(), emptyMap()))
    }

    @Test
    fun `an empty tile goes a moment after the last answer, not before`() {
        assertEquals(1.6, DashboardEmptyTilePolicy.loadingTimeoutSeconds, 0.0)
        assertFalse(hides(state = noData, after = 1.0))
        assertTrue(hides(state = noData, after = 1.6))
        assertTrue(hides(state = noData))
    }

    @Test
    fun `what is on its way or has something to say stays`() {
        val states = listOf(
            null, MetricDataState.Unknown, MetricDataState.Loading, ready, MetricDataState.Empty(EmptyReason.SourceFiltered),
            MetricDataState.Empty(EmptyReason.OutsideRange(latestAt = settled.addingTimeInterval(-45 * 86_400.0))),
        )
        for (state in states) assertFalse("$state", hides(state = state))
    }

    @Test
    fun `a value or a line of the server keeps the tile, a single point does not`() {
        assertFalse(hides(metric(latestValue = 22.5), noData))
        assertFalse(hides(metric(sparkline = listOf(22.0, 22.3, 22.1)), noData))
        assertTrue(hides(metric(sparkline = listOf(22.0)), noData))
    }

    @Test
    fun `a placeholder shows once it has something, whatever the clock says`() {
        val placeholder = metric(id = "synth-bodyFat-3")
        for (settledAt in listOf(null, settled)) {
            for (state in listOf(null, MetricDataState.Unknown, MetricDataState.Loading, noData)) {
                assertTrue("$state", hides(placeholder, state, settledAt, 0.0))
            }
            assertFalse(hides(placeholder, ready, settledAt, 0.0))
        }
        assertFalse(hides(metric(latestValue = 22.5, id = "synth-bodyFat-3"), state = null))
        assertFalse(hides(metric(sparkline = listOf(1.0, 2.0), id = "synth-bodyFat-3"), state = null))
    }
}
